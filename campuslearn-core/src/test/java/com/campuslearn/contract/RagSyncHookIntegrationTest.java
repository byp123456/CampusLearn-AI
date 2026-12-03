package com.campuslearn.contract;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.dto.CourseStatusResult;
import com.campuslearn.ai.dto.RagDocumentDeleteResult;
import com.campuslearn.ai.exception.AiServiceUnavailableException;
import com.campuslearn.common.ratelimit.RateLimitService;
import com.campuslearn.common.security.SessionInfo;
import com.campuslearn.common.security.SessionTokenService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.net.ConnectException;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * M2 T2.11 / G5 MAJ-03 同步钩子集成测试（真实 MySQL + 真实事务 + AFTER_COMMIT 监听器；内部客户端 Mock）：
 * <ul>
 *   <li>课程上下架（{@code PATCH /api/v1/courses/{id}/status}）提交后<b>异步</b>调用内部 course-status（§11.7.2）；</li>
 *   <li>M1.6 文档删除（{@code DELETE /courses/{id}/documents/{documentId}}）提交后<b>异步</b>调用内部 delete（§11.7.1）；</li>
 *   <li><b>MAJ-03：ai-service 挂起（客户端阻塞）时主接口必须远小于阻塞时长返回</b>，客户端最终仍被调用；</li>
 *   <li>内部调用失败只 warn：主链路仍成功、业务数据已提交；事务回滚/非法流转不触发远程调用。</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.test.security.permit-all=false"
})
class RagSyncHookIntegrationTest {

    private static final String TEACHER_TOKEN = "rag-hook-teacher-token";
    /** 主接口返回耗时阈值：远小于“客户端阻塞 3s”的挂起时长。 */
    private static final long NON_BLOCKING_MAX_MILLIS = 1500L;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockBean
    private SessionTokenService sessionTokenService;
    @MockBean
    private RateLimitService rateLimitService;
    @MockBean
    private InternalAiClient internalAiClient;

    private long teacherId;
    private long courseId;
    private long draftCourseId;
    private long fileId;

    @BeforeEach
    void setUp() {
        RagContractFixture.cleanup(jdbcTemplate);
        teacherId = RagContractFixture.insertUser(jdbcTemplate, "rag_hook_teacher_", "TEACHER");
        courseId = RagContractFixture.insertCourse(jdbcTemplate,
                "RAG契约钩子课程-" + System.nanoTime(), teacherId, "ON_SHELF");
        draftCourseId = RagContractFixture.insertCourse(jdbcTemplate,
                "RAG契约钩子草稿-" + System.nanoTime(), teacherId, "DRAFT");
        fileId = RagContractFixture.insertFile(jdbcTemplate, "hook-course.pdf", "application/pdf",
                "COURSE_DOC", teacherId);
        when(sessionTokenService.getSession(TEACHER_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(teacherId, "TEACHER", "ACTIVE")));
    }

    @AfterEach
    void tearDown() {
        RagContractFixture.cleanup(jdbcTemplate);
    }

    // ------------------------------------------------------------------ 课程上下架

    @Test
    @DisplayName("课程下架 → 事务提交后异步调用内部 course-status（onShelf=false），主链路返回 200")
    void offShelfShouldCallInternalCourseStatusAfterCommit() throws Exception {
        when(internalAiClient.ragCourseStatus(courseId, false))
                .thenReturn(new CourseStatusResult(courseId, false));

        mockMvc.perform(patch("/api/v1/courses/" + courseId + "/status")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"OFF_SHELF\",\"reason\":\"违规\",\"confirm\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("OFF_SHELF"));

        verify(internalAiClient, timeout(3000)).ragCourseStatus(courseId, false);
        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM courses WHERE id = ?", String.class, courseId);
        assertThat(status).isEqualTo("OFF_SHELF");
    }

    @Test
    @DisplayName("重新上架 → 异步同步 onShelf=true")
    void onShelfShouldCallInternalCourseStatusWithTrue() throws Exception {
        jdbcTemplate.update("UPDATE courses SET status = 'OFF_SHELF' WHERE id = ?", courseId);
        when(internalAiClient.ragCourseStatus(courseId, true))
                .thenReturn(new CourseStatusResult(courseId, true));

        mockMvc.perform(patch("/api/v1/courses/" + courseId + "/status")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ON_SHELF\",\"reason\":null,\"confirm\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ON_SHELF"));

        verify(internalAiClient, timeout(3000)).ragCourseStatus(courseId, true);
    }

    @Test
    @DisplayName("内部同步失败只 warn：主链路仍 200、课程状态已提交，不抛 5xx")
    void courseStatusSyncFailureDoesNotAffectMainFlow() throws Exception {
        when(internalAiClient.ragCourseStatus(anyLong(), anyBoolean())).thenThrow(
                AiServiceUnavailableException.networkFailure("POST /internal/v1/rag/course-status",
                        new ConnectException("Connection refused")));

        mockMvc.perform(patch("/api/v1/courses/" + courseId + "/status")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"OFF_SHELF\",\"reason\":\"违规\",\"confirm\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        verify(internalAiClient, timeout(3000)).ragCourseStatus(courseId, false);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM courses WHERE id = ?", String.class, courseId)).isEqualTo("OFF_SHELF");
    }

    @Test
    @DisplayName("非法状态流转（事务回滚）→ 不触发远程同步")
    void illegalTransitionShouldNotCallInternalSync() throws Exception {
        mockMvc.perform(patch("/api/v1/courses/" + draftCourseId + "/status")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"OFF_SHELF\",\"reason\":\"违规\",\"confirm\":true}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(4002));

        verify(internalAiClient, never()).ragCourseStatus(anyLong(), anyBoolean());
    }

    @Test
    @DisplayName("MAJ-03：ai-service 挂起（客户端 sleep 3s）时课程下架接口远小于 3s 返回，客户端最终仍被调用")
    void hangingAiServiceShouldNotBlockCourseStatusRequest() throws Exception {
        when(internalAiClient.ragCourseStatus(courseId, false)).thenAnswer(invocation -> {
            Thread.sleep(3000L);
            return new CourseStatusResult(courseId, false);
        });

        long startNanos = System.nanoTime();
        mockMvc.perform(patch("/api/v1/courses/" + courseId + "/status")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"OFF_SHELF\",\"reason\":\"违规\",\"confirm\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        long elapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;

        assertThat(elapsedMillis)
                .as("ai-service 挂起 3s，课程状态接口应远小于该时长返回；实测 %dms", elapsedMillis)
                .isLessThan(NON_BLOCKING_MAX_MILLIS);
        verify(internalAiClient, timeout(5000)).ragCourseStatus(courseId, false);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM courses WHERE id = ?", String.class, courseId)).isEqualTo("OFF_SHELF");
    }

    // ------------------------------------------------------------------ 文档删除

    @Test
    @DisplayName("M1.6 文档删除 → 事务提交后异步调用内部 deleteRagDocument，主链路返回 200")
    void documentDeleteShouldCallInternalDeleteAfterCommit() throws Exception {
        long documentId = RagContractFixture.insertDocument(jdbcTemplate, courseId, fileId,
                "待删文档", teacherId);
        when(internalAiClient.deleteRagDocument(documentId))
                .thenReturn(new RagDocumentDeleteResult(documentId, true, "2026-12-03T10:00:00+08:00"));

        mockMvc.perform(delete("/api/v1/courses/" + courseId + "/documents/" + documentId)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        verify(internalAiClient, timeout(3000)).deleteRagDocument(documentId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM course_documents WHERE id = ?", Long.class, documentId)).isZero();
    }

    @Test
    @DisplayName("文档删除同步失败只 warn：主链路仍 200，业务行已删除")
    void documentDeleteSyncFailureDoesNotAffectMainFlow() throws Exception {
        long documentId = RagContractFixture.insertDocument(jdbcTemplate, courseId, fileId,
                "同步失败文档", teacherId);
        when(internalAiClient.deleteRagDocument(documentId)).thenThrow(
                AiServiceUnavailableException.networkFailure("DELETE /internal/v1/rag/documents",
                        new ConnectException("Connection refused")));

        mockMvc.perform(delete("/api/v1/courses/" + courseId + "/documents/" + documentId)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        verify(internalAiClient, timeout(3000)).deleteRagDocument(documentId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM course_documents WHERE id = ?", Long.class, documentId)).isZero();
    }

    @Test
    @DisplayName("MAJ-03：ai-service 挂起（客户端 sleep 3s）时文档删除接口远小于 3s 返回，客户端最终仍被调用")
    void hangingAiServiceShouldNotBlockDocumentDeleteRequest() throws Exception {
        long documentId = RagContractFixture.insertDocument(jdbcTemplate, courseId, fileId,
                "挂起删除文档", teacherId);
        when(internalAiClient.deleteRagDocument(documentId)).thenAnswer(invocation -> {
            Thread.sleep(3000L);
            return new RagDocumentDeleteResult(documentId, true, "2026-12-03T10:00:00+08:00");
        });

        long startNanos = System.nanoTime();
        mockMvc.perform(delete("/api/v1/courses/" + courseId + "/documents/" + documentId)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        long elapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;

        assertThat(elapsedMillis)
                .as("ai-service 挂起 3s，文档删除接口应远小于该时长返回；实测 %dms", elapsedMillis)
                .isLessThan(NON_BLOCKING_MAX_MILLIS);
        verify(internalAiClient, timeout(5000)).deleteRagDocument(documentId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM course_documents WHERE id = ?", Long.class, documentId)).isZero();
    }
}

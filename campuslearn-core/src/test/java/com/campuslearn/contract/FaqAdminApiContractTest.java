package com.campuslearn.contract;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.dto.FaqCreateCommand;
import com.campuslearn.ai.dto.FaqCreatedResult;
import com.campuslearn.ai.dto.FaqDeletedResult;
import com.campuslearn.ai.dto.FaqPageResult;
import com.campuslearn.ai.dto.FaqUpdateCommand;
import com.campuslearn.ai.dto.FaqUpdatedResult;
import com.campuslearn.ai.exception.AiServiceException;
import com.campuslearn.common.ratelimit.RateLimitService;
import com.campuslearn.common.security.SessionInfo;
import com.campuslearn.common.security.SessionTokenService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * M2 T2.12 FAQ 管理公网接口 MockMvc 契约测试（Implements.md v1.4 §9.3/§9.4）：
 * 真实安全链 + 真实 MySQL（课程校验），ai-service 客户端 Mock 隔离。
 *
 * <p>覆盖：新增 201/转发命令/课程校验、分页查询、更新、删除、参数 1001、权限 401/403/2002、
 * 内部 3001 → 公网 404、内部不可用 → 503/7002。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.test.security.permit-all=false"
})
class FaqAdminApiContractTest {

    private static final String FAQ_PATH = "/api/v1/admin/ai/faq";
    private static final String OPERATOR_TOKEN = "faq-operator-token";
    private static final String ADMIN_TOKEN = "faq-admin-token";
    private static final String TEACHER_TOKEN = "faq-teacher-token";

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

    private long operatorId;
    private long adminId;
    private long teacherId;
    private long courseId;

    @BeforeEach
    void setUp() {
        RagContractFixture.cleanup(jdbcTemplate);
        operatorId = RagContractFixture.insertUser(jdbcTemplate, "rag_operator_", "OPERATOR");
        adminId = RagContractFixture.insertUser(jdbcTemplate, "rag_admin_", "ADMIN");
        teacherId = RagContractFixture.insertUser(jdbcTemplate, "rag_teacher_", "TEACHER");
        courseId = RagContractFixture.insertCourse(jdbcTemplate,
                "RAG契约FAQ课程-" + System.nanoTime(), teacherId, "ON_SHELF");

        when(sessionTokenService.getSession(OPERATOR_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(operatorId, "OPERATOR", "ACTIVE")));
        when(sessionTokenService.getSession(ADMIN_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(adminId, "ADMIN", "ACTIVE")));
        when(sessionTokenService.getSession(TEACHER_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(teacherId, "TEACHER", "ACTIVE")));
    }

    @AfterEach
    void tearDown() {
        RagContractFixture.cleanup(jdbcTemplate);
    }

    // ------------------------------------------------------------------ 9.3 新增

    @Test
    @DisplayName("新增 FAQ：201 + data.faqId；转发 question/answer/courseId/enabled 给内部接口")
    void createFaqReturns201AndForwardsCommand() throws Exception {
        when(internalAiClient.createFaq(any()))
                .thenReturn(new FaqCreatedResult(7L, true, "2026-12-03T10:00:00+08:00"));

        mockMvc.perform(post(FAQ_PATH)
                        .header("Authorization", "Bearer " + OPERATOR_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"如何联系教师\",\"answer\":\"课程页咨询\",\"courseId\":"
                                + courseId + ",\"enabled\":false}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.faqId").value(7));

        ArgumentCaptor<FaqCreateCommand> captor = ArgumentCaptor.forClass(FaqCreateCommand.class);
        verify(internalAiClient).createFaq(captor.capture());
        assertThat(captor.getValue().question()).isEqualTo("如何联系教师");
        assertThat(captor.getValue().answer()).isEqualTo("课程页咨询");
        assertThat(captor.getValue().courseId()).isEqualTo(courseId);
        assertThat(captor.getValue().enabled()).isFalse();
    }

    @Test
    @DisplayName("新增 FAQ 参数校验 → 400/1001（question/answer 空或超长）")
    void createFaqValidation() throws Exception {
        assertBadRequest("{\"answer\":\"回答\"}");
        assertBadRequest("{\"question\":\"  \",\"answer\":\"回答\"}");
        assertBadRequest("{\"question\":\"" + "x".repeat(501) + "\",\"answer\":\"回答\"}");
        assertBadRequest("{\"question\":\"问题\",\"answer\":\"x".repeat(1000) + "y\"}");
        verify(internalAiClient, never()).createFaq(any());
    }

    @Test
    @DisplayName("新增 FAQ：课程不存在 → 404/3001 且不调用内部接口")
    void createFaqRejectsUnknownCourse() throws Exception {
        mockMvc.perform(post(FAQ_PATH)
                        .header("Authorization", "Bearer " + ADMIN_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"问题\",\"answer\":\"回答\",\"courseId\":999999999}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001));
        verify(internalAiClient, never()).createFaq(any());
    }

    @Test
    @DisplayName("FAQ 写接口权限：TEACHER 403/2002、匿名 401/2001")
    void createFaqPermissions() throws Exception {
        mockMvc.perform(post(FAQ_PATH)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"问题\",\"answer\":\"回答\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));

        mockMvc.perform(post(FAQ_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"问题\",\"answer\":\"回答\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2001));
        verify(internalAiClient, never()).createFaq(any());
    }

    // ------------------------------------------------------------------ 9.4 查询/更新/删除

    @Test
    @DisplayName("FAQ 分页查询：分页字段 + courseId 过滤转发；非法分页 1002；课程不存在 3001")
    void listFaqReturnsPage() throws Exception {
        when(internalAiClient.listFaqPage(anyLong(), isNull(), anyInt(), anyInt()))
                .thenReturn(new FaqPageResult(List.of(new FaqPageResult.Item(7L, "问题", "回答",
                        courseId, true, "2026-12-03T10:00:00+08:00",
                        "2026-12-03T10:00:00+08:00")), 1L, 10L, 1L, 1L));

        mockMvc.perform(get(FAQ_PATH)
                        .header("Authorization", "Bearer " + OPERATOR_TOKEN)
                        .param("courseId", String.valueOf(courseId))
                        .param("page", "1")
                        .param("pageSize", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.records.length()").value(1))
                .andExpect(jsonPath("$.data.records[0].faqId").value(7))
                .andExpect(jsonPath("$.data.records[0].enabled").value(true))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.totalPages").value(1));
        verify(internalAiClient).listFaqPage(courseId, null, 1, 10);

        mockMvc.perform(get(FAQ_PATH)
                        .header("Authorization", "Bearer " + ADMIN_TOKEN)
                        .param("page", "1")
                        .param("pageSize", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1002));

        mockMvc.perform(get(FAQ_PATH)
                        .header("Authorization", "Bearer " + ADMIN_TOKEN)
                        .param("courseId", "999999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001));
    }

    @Test
    @DisplayName("更新 FAQ：200 + faqId/updatedAt；enabled 缺省 true；不存在 → 404/3001")
    void updateFaqForwardsFullCommand() throws Exception {
        when(internalAiClient.updateFaq(anyLong(), any())).thenReturn(
                new FaqUpdatedResult(7L, "2026-12-03T11:00:00+08:00"));

        mockMvc.perform(put(FAQ_PATH + "/7")
                        .header("Authorization", "Bearer " + OPERATOR_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"新问题\",\"answer\":\"新回答\",\"courseId\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.faqId").value(7))
                .andExpect(jsonPath("$.data.updatedAt").value("2026-12-03T11:00:00+08:00"));

        ArgumentCaptor<FaqUpdateCommand> captor = ArgumentCaptor.forClass(FaqUpdateCommand.class);
        verify(internalAiClient).updateFaq(org.mockito.ArgumentMatchers.eq(7L), captor.capture());
        assertThat(captor.getValue().question()).isEqualTo("新问题");
        assertThat(captor.getValue().courseId()).isNull();
        assertThat(captor.getValue().enabled()).isTrue();

        when(internalAiClient.updateFaq(org.mockito.ArgumentMatchers.eq(999L), any()))
                .thenThrow(new AiServiceException(3001, 404, "t", "FAQ 不存在"));
        mockMvc.perform(put(FAQ_PATH + "/999")
                        .header("Authorization", "Bearer " + OPERATOR_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"问题\",\"answer\":\"回答\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001));
    }

    @Test
    @DisplayName("删除 FAQ：200 + {faqId,deleted:true}；不存在 → 404/3001；教师 403")
    void deleteFaqForwardsAndMapsErrors() throws Exception {
        when(internalAiClient.deleteFaq(7L)).thenReturn(new FaqDeletedResult(7L, true));
        mockMvc.perform(delete(FAQ_PATH + "/7")
                        .header("Authorization", "Bearer " + ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.faqId").value(7))
                .andExpect(jsonPath("$.data.deleted").value(true));
        verify(internalAiClient).deleteFaq(7L);

        when(internalAiClient.deleteFaq(999L))
                .thenThrow(new AiServiceException(3001, 404, "t", "FAQ 不存在"));
        mockMvc.perform(delete(FAQ_PATH + "/999")
                        .header("Authorization", "Bearer " + ADMIN_TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001));

        mockMvc.perform(delete(FAQ_PATH + "/7")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
    }

    @Test
    @DisplayName("内部 FAQ 不可用 → 503/7002（不泄露内部细节）")
    void internalUnavailableMapsTo7002() throws Exception {
        when(internalAiClient.createFaq(any())).thenThrow(
                com.campuslearn.ai.exception.AiServiceUnavailableException.networkFailure(
                        "POST /internal/v1/faq", new java.net.ConnectException("Connection refused")));

        mockMvc.perform(post(FAQ_PATH)
                        .header("Authorization", "Bearer " + OPERATOR_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"问题\",\"answer\":\"回答\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(7002));
    }

    // ------------------------------------------------------------------ helpers

    private void assertBadRequest(String body) throws Exception {
        mockMvc.perform(post(FAQ_PATH)
                        .header("Authorization", "Bearer " + OPERATOR_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }
}

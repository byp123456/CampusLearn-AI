package com.campuslearn.contract;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.dto.RagDocumentDeleteResult;
import com.campuslearn.ai.dto.RagIngestCommand;
import com.campuslearn.ai.dto.RagIngestResult;
import com.campuslearn.ai.dto.RagIngestTask;
import com.campuslearn.ai.dto.RagSearchResult;
import com.campuslearn.ai.exception.AiServiceException;
import com.campuslearn.ai.exception.AiServiceUnavailableException;
import com.campuslearn.common.ratelimit.RateLimitService;
import com.campuslearn.common.security.SessionInfo;
import com.campuslearn.common.security.SessionTokenService;
import com.jayway.jsonpath.JsonPath;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * M2 T2.11 RAG 管理公网接口 MockMvc 契约测试（Implements.md v1.4 §8.1–§8.5）：
 * 真实安全链 + 真实 MySQL（V10 迁移后的 {@code course_documents}），ai-service 客户端 Mock 隔离。
 *
 * <p>覆盖矩阵：入库 202/业务落库/内部命令/失败态；任务状态转发与教师越权；文档列表分页/过滤/归属；
 * 删除软删 + 内部同步；检索调试权限；参数 1001、权限 401/403/2002、课程与文件 3001。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.test.security.permit-all=false"
})
class RagAdminApiContractTest {

    private static final String INGEST_PATH = "/api/v1/admin/rag/ingest";
    private static final String DOCUMENTS_PATH = "/api/v1/admin/rag/documents";
    private static final String SEARCH_PATH = "/api/v1/admin/rag/search";
    private static final String TRACE_ID = "trace-rag-admin-0001";

    private static final String TEACHER_TOKEN = "rag-teacher-token";
    private static final String OTHER_TEACHER_TOKEN = "rag-other-teacher-token";
    private static final String OPERATOR_TOKEN = "rag-operator-token";
    private static final String ADMIN_TOKEN = "rag-admin-token";
    private static final String STUDENT_TOKEN = "rag-student-token";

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
    private long otherTeacherId;
    private long operatorId;
    private long adminId;
    private long studentId;
    private long courseId;
    private long otherCourseId;
    private long fileId;
    private long otherFileId;

    @BeforeEach
    void setUp() {
        RagContractFixture.cleanup(jdbcTemplate);
        teacherId = RagContractFixture.insertUser(jdbcTemplate, "rag_teacher_", "TEACHER");
        otherTeacherId = RagContractFixture.insertUser(jdbcTemplate, "rag_teacher2_", "TEACHER");
        operatorId = RagContractFixture.insertUser(jdbcTemplate, "rag_operator_", "OPERATOR");
        adminId = RagContractFixture.insertUser(jdbcTemplate, "rag_admin_", "ADMIN");
        studentId = RagContractFixture.insertUser(jdbcTemplate, "rag_student_", "STUDENT");
        courseId = RagContractFixture.insertCourse(jdbcTemplate,
                "RAG契约课程A-" + System.nanoTime(), teacherId, "ON_SHELF");
        otherCourseId = RagContractFixture.insertCourse(jdbcTemplate,
                "RAG契约课程B-" + System.nanoTime(), otherTeacherId, "ON_SHELF");
        fileId = RagContractFixture.insertFile(jdbcTemplate, "course-a.pdf", "application/pdf",
                "COURSE_DOC", teacherId);
        otherFileId = RagContractFixture.insertFile(jdbcTemplate, "course-b.md", "text/markdown",
                "COURSE_DOC", otherTeacherId);

        when(sessionTokenService.getSession(TEACHER_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(teacherId, "TEACHER", "ACTIVE")));
        when(sessionTokenService.getSession(OTHER_TEACHER_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(otherTeacherId, "TEACHER", "ACTIVE")));
        when(sessionTokenService.getSession(OPERATOR_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(operatorId, "OPERATOR", "ACTIVE")));
        when(sessionTokenService.getSession(ADMIN_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(adminId, "ADMIN", "ACTIVE")));
        when(sessionTokenService.getSession(STUDENT_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(studentId, "STUDENT", "ACTIVE")));
    }

    @AfterEach
    void tearDown() {
        RagContractFixture.cleanup(jdbcTemplate);
    }

    // ------------------------------------------------------------------ 8.1 入库

    @Test
    @DisplayName("入库 202：业务先落 course_documents(PENDING→PROCESSING)，事务外转发内部命令（字段逐一核对）")
    void ingestShouldPersistBusinessDocumentAndForwardInternalCommand() throws Exception {
        when(internalAiClient.ragIngest(any()))
                .thenReturn(new RagIngestResult("rag-task-0001", "PROCESSING"));

        mockMvc.perform(post(INGEST_PATH)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .header("X-Trace-Id", TRACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ingestBody(courseId, fileId, "course-a.pdf", "PDF",
                                RagContractFixture.CONTENT_HASH, null)))
                .andExpect(status().isAccepted())
                .andExpect(header().string("X-Trace-Id", TRACE_ID))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.documentId").isNumber())
                .andExpect(jsonPath("$.data.ingestTaskId").value("rag-task-0001"))
                .andExpect(jsonPath("$.data.status").value("PROCESSING"));

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT * FROM course_documents WHERE course_id = ? AND file_id = ?", courseId, fileId);
        long documentId = ((Number) row.get("id")).longValue();
        assertThat(row.get("rag_status")).isEqualTo("PROCESSING");
        assertThat(row.get("ingest_task_id")).isEqualTo("rag-task-0001");
        assertThat(row.get("file_type")).isEqualTo("PDF");
        assertThat(row.get("content_hash")).isEqualTo(RagContractFixture.CONTENT_HASH);
        assertThat(row.get("title")).isEqualTo("第一章讲义");

        ArgumentCaptor<RagIngestCommand> captor = ArgumentCaptor.forClass(RagIngestCommand.class);
        verify(internalAiClient, times(1)).ragIngest(captor.capture());
        RagIngestCommand command = captor.getValue();
        assertThat(command.documentId()).isEqualTo(documentId);
        assertThat(command.fileId()).isEqualTo(fileId);
        assertThat(command.courseId()).isEqualTo(courseId);
        assertThat(command.title()).isEqualTo("第一章讲义");
        assertThat(command.sourceUrl()).isEqualTo(RagContractFixture.fileUrl("course-a.pdf"));
        assertThat(command.contentHash()).isEqualTo(RagContractFixture.CONTENT_HASH);
        assertThat(command.fileType()).isEqualTo("PDF");
        assertThat(command.chunkStrategy().size()).isEqualTo(800);
        assertThat(command.chunkStrategy().overlap()).isEqualTo(100);
    }

    @Test
    @DisplayName("入库参数校验 → 400/1001（contentHash/fileType/fileUrl/chunkStrategy/必填字段）")
    void ingestInvalidParametersReturn1001() throws Exception {
        assertIngestBadRequest(ingestBody(courseId, fileId, "course-a.pdf", "PDF", "abc", null));
        assertIngestBadRequest(ingestBody(courseId, fileId, "course-a.pdf", "PDF", "A".repeat(64), null));
        assertIngestBadRequest(ingestBody(courseId, fileId, "course-a.pdf", "EXE",
                RagContractFixture.CONTENT_HASH, null));
        assertIngestBadRequest(ingestBody(courseId, fileId, "course-a.pdf", "PDF",
                RagContractFixture.CONTENT_HASH, "ftp://cdn.example.com/a.pdf"));
        Map<String, Object> noCourse = new java.util.LinkedHashMap<>();
        noCourse.put("documentName", "第一章讲义");
        noCourse.put("fileUrl", RagContractFixture.fileUrl("course-a.pdf"));
        noCourse.put("fileType", "PDF");
        noCourse.put("contentHash", RagContractFixture.CONTENT_HASH);
        assertIngestBadRequest(objectMapperWrite(noCourse));
        assertIngestBadRequest(ingestBodyWithStrategy(courseId, 800, 800));
        verify(internalAiClient, never()).ragIngest(any());
    }

    @Test
    @DisplayName("入库权限/归属：匿名 401/2001、学生 403/2002、教师他人课程 403 且不调用 ai-service")
    void ingestPermissionsAndTeacherOwnership() throws Exception {
        mockMvc.perform(post(INGEST_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ingestBody(courseId, fileId, "course-a.pdf", "PDF",
                                RagContractFixture.CONTENT_HASH, null)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2001));

        mockMvc.perform(post(INGEST_PATH)
                        .header("Authorization", "Bearer " + STUDENT_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ingestBody(courseId, fileId, "course-a.pdf", "PDF",
                                RagContractFixture.CONTENT_HASH, null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));

        mockMvc.perform(post(INGEST_PATH)
                        .header("Authorization", "Bearer " + OTHER_TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ingestBody(courseId, fileId, "course-a.pdf", "PDF",
                                RagContractFixture.CONTENT_HASH, null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
        verify(internalAiClient, never()).ragIngest(any());
    }

    @Test
    @DisplayName("入库课程/文件校验：课程不存在 404/3001、文件 URL 未登记 404/3001、文件 bizType 非 COURSE_DOC 400/1001")
    void ingestResourceValidation() throws Exception {
        when(internalAiClient.ragIngest(any()))
                .thenReturn(new RagIngestResult("rag-task-0002", "PROCESSING"));

        mockMvc.perform(post(INGEST_PATH)
                        .header("Authorization", "Bearer " + ADMIN_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ingestBody(999_999_999L, fileId, "course-a.pdf", "PDF",
                                RagContractFixture.CONTENT_HASH, null)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001));

        mockMvc.perform(post(INGEST_PATH)
                        .header("Authorization", "Bearer " + ADMIN_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ingestBody(courseId, fileId, "not-exists.pdf", "PDF",
                                RagContractFixture.CONTENT_HASH, null)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001));

        long avatarFileId = RagContractFixture.insertFile(jdbcTemplate, "avatar.png", "image/png",
                "AVATAR", teacherId);
        mockMvc.perform(post(INGEST_PATH)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ingestBody(courseId, avatarFileId, "avatar.png", "PDF",
                                RagContractFixture.CONTENT_HASH, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
        verify(internalAiClient, never()).ragIngest(any());
    }

    @Test
    @DisplayName("内部入库失败：503/7002，业务文档标记 FAILED（无半成品 chunk/任务ID），主数据可重试")
    void ingestInternalFailureMarksBusinessFailed() throws Exception {
        when(internalAiClient.ragIngest(any())).thenThrow(AiServiceUnavailableException
                .networkFailure("POST /internal/v1/rag/ingest", new ConnectException("Connection refused")));

        mockMvc.perform(post(INGEST_PATH)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ingestBody(courseId, fileId, "course-a.pdf", "PDF",
                                RagContractFixture.CONTENT_HASH, null)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(7002));

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT * FROM course_documents WHERE course_id = ? AND file_id = ?", courseId, fileId);
        assertThat(row.get("rag_status")).isEqualTo("FAILED");
        assertThat(row.get("ingest_task_id")).isNull();
        verify(internalAiClient, times(1)).ragIngest(any());
    }

    @Test
    @DisplayName("重复入库（同课程+同文件）复用同一 documentId，业务只落一行，内部幂等由 documentId+hash 保证")
    void repeatedIngestReusesSameBusinessDocument() throws Exception {
        when(internalAiClient.ragIngest(any()))
                .thenReturn(new RagIngestResult("rag-task-0003", "PROCESSING"));
        String body = ingestBody(courseId, fileId, "course-a.pdf", "PDF",
                RagContractFixture.CONTENT_HASH, null);

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post(INGEST_PATH)
                            .header("Authorization", "Bearer " + TEACHER_TOKEN)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isAccepted())
                    .andExpect(jsonPath("$.code").value(0));
        }
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM course_documents WHERE course_id = ? AND file_id = ?",
                Long.class, courseId, fileId);
        assertThat(count).isEqualTo(1L);
        verify(internalAiClient, times(2)).ragIngest(any());
    }

    @Test
    @DisplayName("G5 MAJ-02：删除后重新入库 → 新建业务文档（新 documentId），旧 DELETED 行不变，未删重复入库仍幂等")
    void reIngestAfterDeleteCreatesNewDocumentId() throws Exception {
        when(internalAiClient.ragIngest(any()))
                .thenReturn(new RagIngestResult("rag-task-2001", "PROCESSING"),
                        new RagIngestResult("rag-task-2002", "PROCESSING"),
                        new RagIngestResult("rag-task-2003", "PROCESSING"));
        String hash1 = RagContractFixture.CONTENT_HASH;
        String hash2 = "b".repeat(64);

        // 1) 首次入库：业务落一行未删文档（PROCESSING）
        mockMvc.perform(post(INGEST_PATH)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ingestBody(courseId, fileId, "course-a.pdf", "PDF", hash1, null)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.ingestTaskId").value("rag-task-2001"));
        long firstDocumentId = activeDocumentId(courseId, fileId);
        verify(internalAiClient, times(1)).ragIngest(any());

        // 2) 删除文档：业务软删 DELETED，内部删除异步触发（G5 MAJ-03）
        mockMvc.perform(delete(DOCUMENTS_PATH + "/" + firstDocumentId)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        verify(internalAiClient, timeout(3000)).deleteRagDocument(firstDocumentId);
        Map<String, Object> deletedRow = jdbcTemplate.queryForMap(
                "SELECT * FROM course_documents WHERE id = ?", firstDocumentId);
        assertThat(((Number) deletedRow.get("deleted")).intValue()).isEqualTo(1);
        assertThat(deletedRow.get("rag_status")).isEqualTo("DELETED");
        assertThat(deletedRow.get("title")).isEqualTo("第一章讲义");
        assertThat(deletedRow.get("content_hash")).isEqualTo(hash1);
        assertThat(deletedRow.get("ingest_task_id")).isEqualTo("rag-task-2001");

        // 3) 删除后再次入库：必须新建业务文档行（新 documentId），不得复用/复活 DELETED 行
        MvcResult secondIngest = mockMvc.perform(post(INGEST_PATH)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ingestBodyWithTitleAndHash(courseId, fileId, "course-a.pdf", "PDF",
                                "再入库讲义", hash2)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.ingestTaskId").value("rag-task-2002"))
                .andReturn();
        long secondDocumentId = jsonLong(secondIngest, "$.data.documentId");
        assertThat(secondDocumentId)
                .as("删除后重入必须返回新的 documentId")
                .isNotEqualTo(firstDocumentId);

        ArgumentCaptor<RagIngestCommand> ingestCaptor = ArgumentCaptor.forClass(RagIngestCommand.class);
        verify(internalAiClient, times(2)).ragIngest(ingestCaptor.capture());
        assertThat(ingestCaptor.getAllValues().get(0).documentId()).isEqualTo(firstDocumentId);
        assertThat(ingestCaptor.getAllValues().get(1).documentId())
                .as("内部 ingest 必须使用新 documentId（旧 DELETED id 会被 ai-service 以 3001 拒绝）")
                .isEqualTo(secondDocumentId);

        Map<String, Object> newRow = jdbcTemplate.queryForMap(
                "SELECT * FROM course_documents WHERE id = ?", secondDocumentId);
        assertThat(((Number) newRow.get("deleted")).intValue()).isZero();
        assertThat(newRow.get("rag_status")).isEqualTo("PROCESSING");
        assertThat(newRow.get("title")).isEqualTo("再入库讲义");
        assertThat(newRow.get("content_hash")).isEqualTo(hash2);
        assertThat(newRow.get("ingest_task_id")).isEqualTo("rag-task-2002");

        // 旧 DELETED 行保持不变
        Map<String, Object> oldRowAfter = jdbcTemplate.queryForMap(
                "SELECT * FROM course_documents WHERE id = ?", firstDocumentId);
        assertThat(((Number) oldRowAfter.get("deleted")).intValue()).isEqualTo(1);
        assertThat(oldRowAfter.get("rag_status")).isEqualTo("DELETED");
        assertThat(oldRowAfter.get("title")).isEqualTo("第一章讲义");
        assertThat(oldRowAfter.get("content_hash")).isEqualTo(hash1);
        assertThat(oldRowAfter.get("ingest_task_id")).isEqualTo("rag-task-2001");

        // 4) 未删同一文件重复入库：仍幂等复用新 documentId，不新增行
        MvcResult thirdIngest = mockMvc.perform(post(INGEST_PATH)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ingestBodyWithTitleAndHash(courseId, fileId, "course-a.pdf", "PDF",
                                "再入库讲义", hash2)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.ingestTaskId").value("rag-task-2003"))
                .andReturn();
        assertThat(jsonLong(thirdIngest, "$.data.documentId"))
                .as("未删除时重复入库必须复用同一 documentId")
                .isEqualTo(secondDocumentId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM course_documents WHERE course_id = ? AND file_id = ?",
                Long.class, courseId, fileId)).isEqualTo(2L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM course_documents WHERE course_id = ? AND file_id = ? AND deleted = 0",
                Long.class, courseId, fileId)).isEqualTo(1L);
    }

    // ------------------------------------------------------------------ 8.2 任务状态

    @Test
    @DisplayName("任务状态 200：字段转发 + 教师归属校验 + 业务状态回填 SUCCESS")
    void taskStatusForwardsAndBackfillsBusinessStatus() throws Exception {
        long documentId = RagContractFixture.insertDocument(jdbcTemplate, courseId, fileId,
                "第一章讲义", teacherId);
        RagContractFixture.markRagStatus(jdbcTemplate, documentId, "PROCESSING", "rag-task-0010",
                "PDF", RagContractFixture.CONTENT_HASH);
        when(internalAiClient.ragIngestStatus("rag-task-0010")).thenReturn(new RagIngestTask(
                "rag-task-0010", documentId, "SUCCESS", null, false, 12, 1,
                "2026-12-03T10:00:00+08:00"));

        mockMvc.perform(get(INGEST_PATH + "/rag-task-0010")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.taskId").value("rag-task-0010"))
                .andExpect(jsonPath("$.data.documentId").value(documentId))
                .andExpect(jsonPath("$.data.courseId").value(courseId))
                .andExpect(jsonPath("$.data.status").value("SUCCESS"))
                .andExpect(jsonPath("$.data.chunkCount").value(12))
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.retryable").value(false));

        String status = jdbcTemplate.queryForObject(
                "SELECT rag_status FROM course_documents WHERE id = ?", String.class, documentId);
        assertThat(status).isEqualTo("SUCCESS");
    }

    @Test
    @DisplayName("任务状态权限/错误：教师他人课程 403、未知任务 404/3001、非法 taskId 400/1001、匿名 401")
    void taskStatusPermissionAndErrors() throws Exception {
        long otherDocId = RagContractFixture.insertDocument(jdbcTemplate, otherCourseId, otherFileId,
                "他人课程文档", otherTeacherId);
        when(internalAiClient.ragIngestStatus("rag-task-0011"))
                .thenReturn(new RagIngestTask("rag-task-0011", otherDocId, "PROCESSING", null,
                        false, 0, 1, "2026-12-03T10:00:00+08:00"));

        mockMvc.perform(get(INGEST_PATH + "/rag-task-0011")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));

        when(internalAiClient.ragIngestStatus("rag-task-404")).thenThrow(
                new AiServiceException(3001, 404, "t", "任务不存在"));
        mockMvc.perform(get(INGEST_PATH + "/rag-task-404")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001));

        mockMvc.perform(get(INGEST_PATH + "/bad task id!")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));

        mockMvc.perform(get(INGEST_PATH + "/rag-task-0011"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2001));
    }

    // ------------------------------------------------------------------ 8.3 文档列表

    @Test
    @DisplayName("文档列表：分页字段/字段映射（fileType 推导、freePreview、status），教师仅本人课程")
    void listDocumentsPagedWithTeacherScope() throws Exception {
        long legacyDocId = RagContractFixture.insertDocument(jdbcTemplate, courseId, fileId,
                "M1.6 存量预览文档", teacherId);
        jdbcTemplate.update("UPDATE course_documents SET free_preview = 1 WHERE id = ?", legacyDocId);
        long otherFileIdForTeacher = RagContractFixture.insertFile(jdbcTemplate, "teacher-a2.md",
                "text/markdown", "COURSE_DOC", teacherId);
        long ragDocId = RagContractFixture.insertDocument(jdbcTemplate, courseId, otherFileIdForTeacher,
                "RAG 已入库文档", teacherId);
        RagContractFixture.markRagStatus(jdbcTemplate, ragDocId, "SUCCESS", "rag-task-0020",
                "MARKDOWN", RagContractFixture.CONTENT_HASH);
        long otherDocId = RagContractFixture.insertDocument(jdbcTemplate, otherCourseId, otherFileId,
                "他人课程文档", otherTeacherId);

        mockMvc.perform(get(DOCUMENTS_PATH)
                        .header("Authorization", "Bearer " + ADMIN_TOKEN)
                        .param("courseId", String.valueOf(courseId))
                        .param("page", "1")
                        .param("pageSize", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.records.length()").value(2))
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.pageSize").value(10))
                .andExpect(jsonPath("$.data.totalPages").value(1))
                .andExpect(jsonPath("$.data.records[0].documentId").value(ragDocId))
                .andExpect(jsonPath("$.data.records[0].fileType").value("MARKDOWN"))
                .andExpect(jsonPath("$.data.records[0].status").value("SUCCESS"))
                .andExpect(jsonPath("$.data.records[1].documentId").value(legacyDocId))
                .andExpect(jsonPath("$.data.records[1].fileType").value("PDF"))
                .andExpect(jsonPath("$.data.records[1].freePreview").value(true))
                .andExpect(jsonPath("$.data.records[1].status").value("NOT_INGESTED"));

        // 教师不带 courseId → 只返回本人课程文档（不含他人课程文档）
        mockMvc.perform(get(DOCUMENTS_PATH)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.records[*].documentId",
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem((int) otherDocId))));

        // 教师查询他人课程 → 403；非法 status → 1001；分页非法 → 1002
        mockMvc.perform(get(DOCUMENTS_PATH)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .param("courseId", String.valueOf(otherCourseId)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
        mockMvc.perform(get(DOCUMENTS_PATH)
                        .header("Authorization", "Bearer " + ADMIN_TOKEN)
                        .param("status", "UNKNOWN"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
        mockMvc.perform(get(DOCUMENTS_PATH)
                        .header("Authorization", "Bearer " + ADMIN_TOKEN)
                        .param("page", "1")
                        .param("pageSize", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1002));

        // 软删文档不出现在列表
        jdbcTemplate.update("UPDATE course_documents SET deleted = 1, rag_status = 'DELETED' WHERE id = ?",
                legacyDocId);
        mockMvc.perform(get(DOCUMENTS_PATH)
                        .header("Authorization", "Bearer " + ADMIN_TOKEN)
                        .param("courseId", String.valueOf(courseId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));
    }

    // ------------------------------------------------------------------ 8.4 删除

    @Test
    @DisplayName("删除文档：业务软删 + 提交后调用内部删除（幂等），列表不可见")
    void deleteDocumentSoftDeletesAndSyncsInternalDelete() throws Exception {
        long documentId = RagContractFixture.insertDocument(jdbcTemplate, courseId, fileId,
                "待删文档", teacherId);
        when(internalAiClient.deleteRagDocument(documentId))
                .thenReturn(new RagDocumentDeleteResult(documentId, true, "2026-12-03T10:00:00+08:00"));

        mockMvc.perform(delete(DOCUMENTS_PATH + "/" + documentId)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.documentId").value(documentId))
                .andExpect(jsonPath("$.data.deleted").value(true));
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT deleted, rag_status FROM course_documents WHERE id = ?", documentId);
        assertThat(((Number) row.get("deleted")).intValue()).isEqualTo(1);
        assertThat(row.get("rag_status")).isEqualTo("DELETED");
        // G5 MAJ-03：内部删除改为事务提交后异步执行，接口返回后异步最终仍会调用客户端
        verify(internalAiClient, timeout(3000).times(1)).deleteRagDocument(documentId);

        // 幂等重复删除：仍 200，且再次触发内部删除（保证向量最终清理）
        mockMvc.perform(delete(DOCUMENTS_PATH + "/" + documentId)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deleted").value(true));
        verify(internalAiClient, timeout(3000).times(2)).deleteRagDocument(documentId);
    }

    @Test
    @DisplayName("删除权限/不存在/内部失败：教师越权 403 且不调用；不存在 404；内部失败仍 200（主业务已提交）")
    void deleteDocumentPermissionAndFailureTolerance() throws Exception {
        long otherDocId = RagContractFixture.insertDocument(jdbcTemplate, otherCourseId, otherFileId,
                "他人文档", otherTeacherId);

        mockMvc.perform(delete(DOCUMENTS_PATH + "/" + otherDocId)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
        verify(internalAiClient, never()).deleteRagDocument(otherDocId);

        mockMvc.perform(delete(DOCUMENTS_PATH + "/999999999")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001));

        long documentId = RagContractFixture.insertDocument(jdbcTemplate, courseId, fileId,
                "内部删除失败文档", teacherId);
        when(internalAiClient.deleteRagDocument(documentId))
                .thenThrow(AiServiceUnavailableException.networkFailure(
                        "DELETE /internal/v1/rag/documents", new ConnectException("Connection refused")));

        mockMvc.perform(delete(DOCUMENTS_PATH + "/" + documentId)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.deleted").value(true));
        Integer deleted = jdbcTemplate.queryForObject(
                "SELECT deleted FROM course_documents WHERE id = ?", Integer.class, documentId);
        assertThat(deleted).isEqualTo(1);
        // 内部删除失败只 warn（异步尽力）：客户端仍被调用，主链路不受影响
        verify(internalAiClient, timeout(3000)).deleteRagDocument(documentId);
    }

    // ------------------------------------------------------------------ 8.5 检索调试

    @Test
    @DisplayName("检索调试 200（OPERATOR）：转发命令 + chunks/过滤条件回显")
    void searchForwardsAndEchoesFilters() throws Exception {
        when(internalAiClient.ragSearch(any())).thenReturn(new RagSearchResult(List.of(
                new RagSearchResult.RagChunk(11L, 90001L, courseId, "讲义", 0, "第一章内容", 0.8123))));

        mockMvc.perform(post(SEARCH_PATH)
                        .header("Authorization", "Bearer " + OPERATOR_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":" + courseId + ",\"query\":\"第一章讲什么\","
                                + "\"topK\":5,\"efSearch\":40}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.courseId").value(courseId))
                .andExpect(jsonPath("$.data.onShelfOnly").value(true))
                .andExpect(jsonPath("$.data.chunks.length()").value(1))
                .andExpect(jsonPath("$.data.chunks[0].chunkId").value(11))
                .andExpect(jsonPath("$.data.chunks[0].documentId").value(90001))
                .andExpect(jsonPath("$.data.chunks[0].similarity").value(0.8123));

        ArgumentCaptor<com.campuslearn.ai.dto.RagSearchCommand> captor =
                ArgumentCaptor.forClass(com.campuslearn.ai.dto.RagSearchCommand.class);
        verify(internalAiClient).ragSearch(captor.capture());
        assertThat(captor.getValue().courseId()).isEqualTo(courseId);
        assertThat(captor.getValue().query()).isEqualTo("第一章讲什么");
        assertThat(captor.getValue().topK()).isEqualTo(5);
        assertThat(captor.getValue().efSearch()).isEqualTo(40);
        assertThat(captor.getValue().onShelfOnly()).isTrue();
    }

    @Test
    @DisplayName("检索调试权限：教师/学生 403/2002、匿名 401；topK 越界 1001；内部 7003 → 503/7003")
    void searchPermissionsAndErrors() throws Exception {
        String body = "{\"courseId\":" + courseId + ",\"query\":\"q\"}";

        mockMvc.perform(post(SEARCH_PATH)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
        mockMvc.perform(post(SEARCH_PATH)
                        .header("Authorization", "Bearer " + STUDENT_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
        mockMvc.perform(post(SEARCH_PATH)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2001));

        mockMvc.perform(post(SEARCH_PATH)
                        .header("Authorization", "Bearer " + ADMIN_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":" + courseId + ",\"query\":\"q\",\"topK\":21}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));

        when(internalAiClient.ragSearch(any())).thenThrow(
                new AiServiceException(7003, 503, "t", "pgvector 超时"));
        ResultActions result = mockMvc.perform(post(SEARCH_PATH)
                .header("Authorization", "Bearer " + ADMIN_TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content(body));
        result.andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(7003));
    }

    // ------------------------------------------------------------------ helpers

    private String ingestBody(long courseId, long fileId, String fileName, String fileType,
                              String contentHash, String fileUrlOverride) {
        String url = fileUrlOverride == null
                ? RagContractFixture.fileUrl(fileName)
                : fileUrlOverride;
        return "{\"courseId\":" + courseId
                + ",\"documentName\":\"第一章讲义\""
                + ",\"fileUrl\":\"" + url + "\""
                + ",\"fileType\":\"" + fileType + "\""
                + ",\"contentHash\":\"" + contentHash + "\""
                + ",\"chunkStrategy\":{\"size\":800,\"overlap\":100}}";
    }

    private String ingestBodyWithStrategy(long courseId, int size, int overlap) {
        return "{\"courseId\":" + courseId
                + ",\"documentName\":\"第一章讲义\""
                + ",\"fileUrl\":\"" + RagContractFixture.fileUrl("course-a.pdf") + "\""
                + ",\"fileType\":\"PDF\""
                + ",\"contentHash\":\"" + RagContractFixture.CONTENT_HASH + "\""
                + ",\"chunkStrategy\":{\"size\":" + size + ",\"overlap\":" + overlap + "}}";
    }

    private String objectMapperWrite(Map<String, Object> body) throws Exception {
        return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(body);
    }

    private String ingestBodyWithTitleAndHash(long courseId, long fileId, String fileName, String fileType,
                                              String documentName, String contentHash) {
        return "{\"courseId\":" + courseId
                + ",\"documentName\":\"" + documentName + "\""
                + ",\"fileUrl\":\"" + RagContractFixture.fileUrl(fileName) + "\""
                + ",\"fileType\":\"" + fileType + "\""
                + ",\"contentHash\":\"" + contentHash + "\""
                + ",\"chunkStrategy\":{\"size\":800,\"overlap\":100}}";
    }

    /** 取 (courseId,fileId) 下未软删文档的 documentId（V11 起同课程+文件可并存 DELETED 历史行）。 */
    private long activeDocumentId(long courseId, long fileId) {
        Long id = jdbcTemplate.queryForObject(
                "SELECT id FROM course_documents WHERE course_id = ? AND file_id = ? AND deleted = 0",
                Long.class, courseId, fileId);
        assertThat(id).as("未删除的课程文档应存在").isNotNull();
        return id;
    }

    private long jsonLong(MvcResult result, String path) throws Exception {
        Number value = JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), path);
        return value.longValue();
    }

    private void assertIngestBadRequest(String body) throws Exception {
        mockMvc.perform(post(INGEST_PATH)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }
}

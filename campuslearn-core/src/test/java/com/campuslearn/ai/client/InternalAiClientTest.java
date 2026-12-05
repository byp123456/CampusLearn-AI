package com.campuslearn.ai.client;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.campuslearn.ai.config.InternalAiProperties;
import com.campuslearn.ai.dto.AiChatCommand;
import com.campuslearn.ai.dto.AiChatResult;
import com.campuslearn.ai.dto.AiHealth;
import com.campuslearn.ai.dto.CourseStatusResult;
import com.campuslearn.ai.dto.FaqCreateCommand;
import com.campuslearn.ai.dto.FaqCreatedResult;
import com.campuslearn.ai.dto.FaqDeletedResult;
import com.campuslearn.ai.dto.FaqListResult;
import com.campuslearn.ai.dto.FaqPageResult;
import com.campuslearn.ai.dto.FaqUpdateCommand;
import com.campuslearn.ai.dto.FaqUpdatedResult;
import com.campuslearn.ai.dto.RagDocumentDeleteResult;
import com.campuslearn.ai.dto.RagIngestCommand;
import com.campuslearn.ai.dto.RagIngestResult;
import com.campuslearn.ai.dto.RagIngestTask;
import com.campuslearn.ai.dto.RagSearchCommand;
import com.campuslearn.ai.dto.RagSearchResult;
import com.campuslearn.ai.exception.AiServiceException;
import com.campuslearn.ai.exception.AiServiceUnavailableException;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.trace.TraceContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 业务侧内部 AI 客户端契约测试（{@code Implements.md} §2/§11/§14）。
 *
 * <p>用 {@link MockRestServiceServer} 捕获真实 RestClient 出站请求：
 * <ul>
 *   <li>四个 X-Internal-* 头 + X-Trace-Id 必须存在，且签名可被<b>独立实现</b>重算通过；</li>
 *   <li>POST body 字段/traceId、GET query 排序、DELETE 空 body 签名均按契约；</li>
 *   <li>非 2xx → {@link AiServiceException}（内部 code/HTTP status），网络异常/超时 → {@link AiServiceUnavailableException}；</li>
 *   <li>不启动 ai-service、不依赖外网（AC-M2-11 允许的内部签名 mock 层验证）。</li>
 * </ul>
 */
class InternalAiClientTest {

    private static final String SECRET = "unit-test-secret";
    private static final String CALLER = "business-monolith";
    private static final String BASE_URL = "http://ai-service.test:8081";
    private static final MediaType JSON_UTF8 = MediaType.parseMediaType("application/json;charset=UTF-8");
    private static final String CONTENT_HASH = "a".repeat(64);

    private static final String HEALTH_DATA = """
            {"status":"UP","components":{"dashscope":{"configured":true,"status":"UP"},
            "postgres.pgvector":{"status":"UP"},"postgres":{"status":"UP","pgvector":"0.8.7"},
            "redis":{"status":"UP"}}}
            """.replace("\n", "");

    private final ObjectMapper objectMapper = new ObjectMapper();

    private MockRestServiceServer server;
    private InternalAiClient client;

    @BeforeEach
    void setUp() {
        TraceContext.clear();
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        InternalAiProperties properties = new InternalAiProperties(
                BASE_URL, 2000, 5000, CALLER,
                new InternalAiProperties.InternalSign(SECRET, ""));
        client = new InternalAiClientImpl(
                builder.build(), new InternalSigner(SECRET, "", CALLER), objectMapper, properties);
    }

    @AfterEach
    void tearDown() {
        TraceContext.clear();
    }

    // ------------------------------------------------------------------ 成功链路

    @Test
    @DisplayName("health：GET 带四件套签名头 + X-Trace-Id，解析 status/components")
    void health_signsRequestAndParsesComponents() {
        TraceContext.set("trace-health-0001");
        server.expect(request -> {
            assertThat(request.getMethod()).isEqualTo(HttpMethod.GET);
            assertThat(request.getURI().toString()).isEqualTo(BASE_URL + "/internal/v1/health");
            assertThat(request.getHeaders().getFirst("X-Trace-Id")).isEqualTo("trace-health-0001");
            AiSignatureVerifier.assertSigned(request, SECRET);
        }).andRespond(withSuccess(okEnvelope(HEALTH_DATA), JSON_UTF8));

        AiHealth health = client.health();

        assertThat(health.status()).isEqualTo("UP");
        assertThat(health.componentStatus("redis")).isEqualTo("UP");
        assertThat(health.componentStatus("postgres.pgvector")).isEqualTo("UP");
        assertThat(health.components().get("dashscope").configured()).isTrue();
        server.verify();
    }

    @Test
    @DisplayName("ragIngest：POST body 含 traceId 且签名覆盖线上原始字节，解析 taskId/status")
    void ragIngest_postsTracedBodyAndParsesResult() throws Exception {
        TraceContext.set("trace-ingest-0001");
        AtomicReference<byte[]> captured = new AtomicReference<>();
        server.expect(request -> {
            assertThat(request.getMethod()).isEqualTo(HttpMethod.POST);
            assertThat(request.getURI().toString()).isEqualTo(BASE_URL + "/internal/v1/rag/ingest");
            assertThat(request.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
            captured.set(((MockClientHttpRequest) request).getBodyAsBytes());
            AiSignatureVerifier.assertSigned(request, SECRET);
        }).andRespond(withSuccess(okEnvelope("{\"taskId\":\"task-1\",\"status\":\"PROCESSING\"}"), JSON_UTF8));

        RagIngestResult result = client.ragIngest(new RagIngestCommand(
                1001L, 2002L, 3003L, "课程讲义", "https://oss.example.com/a.pdf",
                CONTENT_HASH, "PDF", new RagIngestCommand.ChunkStrategy(800, 100)));

        assertThat(result.taskId()).isEqualTo("task-1");
        assertThat(result.status()).isEqualTo("PROCESSING");
        JsonNode body = objectMapper.readTree(captured.get());
        assertThat(body.get("traceId").asText()).isEqualTo("trace-ingest-0001");
        assertThat(body.get("documentId").asLong()).isEqualTo(1001L);
        assertThat(body.get("fileId").asLong()).isEqualTo(2002L);
        assertThat(body.get("courseId").asLong()).isEqualTo(3003L);
        assertThat(body.get("title").asText()).isEqualTo("课程讲义");
        assertThat(body.get("contentHash").asText()).isEqualTo(CONTENT_HASH);
        assertThat(body.get("fileType").asText()).isEqualTo("PDF");
        assertThat(body.get("chunkStrategy").get("size").asInt()).isEqualTo(800);
        assertThat(body.get("chunkStrategy").get("overlap").asInt()).isEqualTo(100);
        server.verify();
    }

    @Test
    @DisplayName("ragSearch：POST 检索命令 + 解析 chunks（T2.5 复用）")
    void ragSearch_postsCommandAndParsesChunks() throws Exception {
        TraceContext.set("trace-search-0001");
        AtomicReference<byte[]> captured = new AtomicReference<>();
        server.expect(request -> {
            assertThat(request.getURI().toString()).isEqualTo(BASE_URL + "/internal/v1/rag/search");
            captured.set(((MockClientHttpRequest) request).getBodyAsBytes());
            AiSignatureVerifier.assertSigned(request, SECRET);
        }).andRespond(withSuccess(okEnvelope("""
                {"chunks":[{"chunkId":11,"documentId":1001,"courseId":20001,"title":"讲义",
                "chunkNo":0,"content":"第一章内容","similarity":0.8123}]}
                """.replace("\n", "")), JSON_UTF8));

        RagSearchResult result = client.ragSearch(
                new RagSearchCommand(20001L, "第一章讲什么", 5, 40, true));

        assertThat(result.chunks()).hasSize(1);
        assertThat(result.chunks().get(0).chunkId()).isEqualTo(11L);
        assertThat(result.chunks().get(0).similarity()).isCloseTo(0.8123, within(1e-9));
        JsonNode body = objectMapper.readTree(captured.get());
        assertThat(body.get("traceId").asText()).isEqualTo("trace-search-0001");
        assertThat(body.get("courseId").asLong()).isEqualTo(20001L);
        assertThat(body.get("query").asText()).isEqualTo("第一章讲什么");
        assertThat(body.get("topK").asInt()).isEqualTo(5);
        assertThat(body.get("efSearch").asInt()).isEqualTo(40);
        assertThat(body.get("onShelfOnly").asBoolean()).isTrue();
        server.verify();
    }

    @Test
    @DisplayName("listFaq：GET 无 body 签名 + courseId query 参与签名（T2.7 复用）")
    void listFaq_signsQueryAndParsesFaqs() {
        TraceContext.set("trace-faq-0001");
        server.expect(request -> {
            assertThat(request.getMethod()).isEqualTo(HttpMethod.GET);
            assertThat(request.getURI().toString()).isEqualTo(BASE_URL + "/internal/v1/faq?courseId=20001");
            assertThat(AiSignatureVerifier.bodyBytes(request)).isEmpty();
            AiSignatureVerifier.assertSigned(request, SECRET);
        }).andRespond(withSuccess(okEnvelope("""
                {"faqs":[{"faqId":7,"question":"如何学习","answer":"请先观看第一章",
                "courseId":20001,"enabled":true,"createdAt":"2026-12-02T10:00:00+08:00",
                "updatedAt":"2026-12-02T10:00:00+08:00"}]}
                """.replace("\n", "")), JSON_UTF8));

        FaqListResult result = client.listFaq(20001L);

        assertThat(result.faqs()).hasSize(1);
        assertThat(result.faqs().get(0).faqId()).isEqualTo(7L);
        assertThat(result.faqs().get(0).answer()).isEqualTo("请先观看第一章");
        assertThat(result.faqs().get(0).enabled()).isTrue();
        server.verify();
    }

    @Test
    @DisplayName("listFaq：课程缺省时无 query（全局兜底模式）")
    void listFaq_withoutCourseIdHasNoQuery() {
        server.expect(request -> {
            assertThat(request.getURI().getRawQuery()).isNull();
            AiSignatureVerifier.assertSigned(request, SECRET);
        }).andRespond(withSuccess(okEnvelope("{\"faqs\":[]}"), JSON_UTF8));

        assertThat(client.listFaq(null).faqs()).isEmpty();
        server.verify();
    }

    @Test
    @DisplayName("listFaqPage：GET 运营分页 query（courseId/enabled/page/pageSize）+ 解析分页字段")
    void listFaqPage_signsPagedQueryAndParsesPage() {
        TraceContext.set("trace-faq-page-0001");
        server.expect(request -> {
            assertThat(request.getMethod()).isEqualTo(HttpMethod.GET);
            assertThat(request.getURI().getRawQuery())
                    .isEqualTo("courseId=20001&enabled=false&page=2&pageSize=10");
            assertThat(AiSignatureVerifier.bodyBytes(request)).isEmpty();
            AiSignatureVerifier.assertSigned(request, SECRET);
        }).andRespond(withSuccess(okEnvelope("""
                {"faqs":[{"faqId":7,"question":"如何学习","answer":"请先观看第一章",
                "courseId":20001,"enabled":false,"createdAt":"2026-12-02T10:00:00+08:00",
                "updatedAt":"2026-12-02T10:00:00+08:00"}],
                "page":2,"pageSize":10,"total":11,"totalPages":2}
                """.replace("\n", "")), JSON_UTF8));

        FaqPageResult result = client.listFaqPage(20001L, false, 2, 10);

        assertThat(result.faqs()).hasSize(1);
        assertThat(result.faqs().get(0).faqId()).isEqualTo(7L);
        assertThat(result.faqs().get(0).enabled()).isFalse();
        assertThat(result.page()).isEqualTo(2L);
        assertThat(result.pageSize()).isEqualTo(10L);
        assertThat(result.total()).isEqualTo(11L);
        assertThat(result.totalPages()).isEqualTo(2L);
        server.verify();
    }

    @Test
    @DisplayName("createFaq：POST 注入 traceId，可选字段 null 不序列化，解析 faqId/enabled/updatedAt")
    void createFaq_postsTracedBody() throws Exception {
        TraceContext.set("trace-faq-create-0001");
        AtomicReference<byte[]> captured = new AtomicReference<>();
        server.expect(request -> {
            assertThat(request.getMethod()).isEqualTo(HttpMethod.POST);
            assertThat(request.getURI().getRawPath()).isEqualTo("/internal/v1/faq");
            captured.set(((MockClientHttpRequest) request).getBodyAsBytes());
            AiSignatureVerifier.assertSigned(request, SECRET);
        }).andRespond(withSuccess(okEnvelope(
                "{\"faqId\":7,\"enabled\":true,\"updatedAt\":\"2026-12-02T10:00:00+08:00\"}"), JSON_UTF8));

        FaqCreatedResult result = client.createFaq(
                new FaqCreateCommand("如何学习", "请先观看第一章", 20001L, null));

        assertThat(result.faqId()).isEqualTo(7L);
        assertThat(result.enabled()).isTrue();
        JsonNode body = objectMapper.readTree(captured.get());
        assertThat(body.get("traceId").asText()).isEqualTo("trace-faq-create-0001");
        assertThat(body.get("question").asText()).isEqualTo("如何学习");
        assertThat(body.get("answer").asText()).isEqualTo("请先观看第一章");
        assertThat(body.get("courseId").asLong()).isEqualTo(20001L);
        assertThat(body.has("enabled")).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("updateFaq：PUT 全量覆盖 body 含 enabled/traceId，路径含 faqId")
    void updateFaq_putsFullBody() throws Exception {
        TraceContext.set("trace-faq-update-0001");
        AtomicReference<byte[]> captured = new AtomicReference<>();
        server.expect(request -> {
            assertThat(request.getMethod()).isEqualTo(HttpMethod.PUT);
            assertThat(request.getURI().getRawPath()).isEqualTo("/internal/v1/faq/7");
            captured.set(((MockClientHttpRequest) request).getBodyAsBytes());
            AiSignatureVerifier.assertSigned(request, SECRET);
        }).andRespond(withSuccess(okEnvelope(
                "{\"faqId\":7,\"updatedAt\":\"2026-12-02T11:00:00+08:00\"}"), JSON_UTF8));

        FaqUpdatedResult result = client.updateFaq(7L,
                new FaqUpdateCommand("新问题", "新回答", null, false));

        assertThat(result.faqId()).isEqualTo(7L);
        assertThat(result.updatedAt()).isNotBlank();
        JsonNode body = objectMapper.readTree(captured.get());
        assertThat(body.get("traceId").asText()).isEqualTo("trace-faq-update-0001");
        assertThat(body.get("question").asText()).isEqualTo("新问题");
        assertThat(body.get("enabled").asBoolean()).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("deleteFaq：DELETE 无 body（空 body sha256 签名），解析 deleted=true")
    void deleteFaq_signsEmptyBody() {
        server.expect(request -> {
            assertThat(request.getMethod()).isEqualTo(HttpMethod.DELETE);
            assertThat(request.getURI().getRawPath()).isEqualTo("/internal/v1/faq/7");
            assertThat(AiSignatureVerifier.bodyBytes(request)).isEmpty();
            AiSignatureVerifier.assertSigned(request, SECRET);
        }).andRespond(withSuccess(okEnvelope("{\"faqId\":7,\"deleted\":true}"), JSON_UTF8));

        FaqDeletedResult result = client.deleteFaq(7L);

        assertThat(result.faqId()).isEqualTo(7L);
        assertThat(result.deleted()).isTrue();
        server.verify();
    }

    @Test
    @DisplayName("ragIngestStatus：GET 路径参数任务状态解析")
    void ragIngestStatus_getsTask() {
        server.expect(request -> {
            assertThat(request.getMethod()).isEqualTo(HttpMethod.GET);
            assertThat(request.getURI().getRawPath()).isEqualTo("/internal/v1/rag/ingest/task-1");
            AiSignatureVerifier.assertSigned(request, SECRET);
        }).andRespond(withSuccess(okEnvelope("""
                {"taskId":"task-1","documentId":1001,"status":"SUCCESS","failCode":null,
                "retryable":false,"chunkCount":12,"version":1,"updatedAt":"2026-12-02T10:00:00+08:00"}
                """.replace("\n", "")), JSON_UTF8));

        RagIngestTask task = client.ragIngestStatus("task-1");

        assertThat(task.taskId()).isEqualTo("task-1");
        assertThat(task.documentId()).isEqualTo(1001L);
        assertThat(task.status()).isEqualTo("SUCCESS");
        assertThat(task.chunkCount()).isEqualTo(12);
        assertThat(task.version()).isEqualTo(1);
        assertThat(task.retryable()).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("deleteRagDocument：DELETE 无 body，按空 body sha256 签名")
    void deleteRagDocument_signsEmptyBody() {
        server.expect(request -> {
            assertThat(request.getMethod()).isEqualTo(HttpMethod.DELETE);
            assertThat(request.getURI().getRawPath()).isEqualTo("/internal/v1/rag/documents/1001");
            assertThat(AiSignatureVerifier.bodyBytes(request)).isEmpty();
            AiSignatureVerifier.assertSigned(request, SECRET);
        }).andRespond(withSuccess(okEnvelope(
                "{\"documentId\":1001,\"deleted\":true,\"deletedAt\":\"2026-12-02T10:00:00+08:00\"}"), JSON_UTF8));

        RagDocumentDeleteResult result = client.deleteRagDocument(1001L);

        assertThat(result.documentId()).isEqualTo(1001L);
        assertThat(result.deleted()).isTrue();
        assertThat(result.deletedAt()).isNotBlank();
        server.verify();
    }

    @Test
    @DisplayName("ragCourseStatus：POST 课程上下架同步（T2.11 复用）")
    void ragCourseStatus_postsOnShelfFlag() throws Exception {
        AtomicReference<byte[]> captured = new AtomicReference<>();
        server.expect(request -> {
            assertThat(request.getURI().getRawPath()).isEqualTo("/internal/v1/rag/course-status");
            captured.set(((MockClientHttpRequest) request).getBodyAsBytes());
            AiSignatureVerifier.assertSigned(request, SECRET);
        }).andRespond(withSuccess(okEnvelope("{\"courseId\":20001,\"onShelf\":false}"), JSON_UTF8));

        CourseStatusResult result = client.ragCourseStatus(20001L, false);

        assertThat(result.courseId()).isEqualTo(20001L);
        assertThat(result.onShelf()).isFalse();
        JsonNode body = objectMapper.readTree(captured.get());
        assertThat(body.get("courseId").asLong()).isEqualTo(20001L);
        assertThat(body.get("onShelf").asBoolean()).isFalse();
        assertThat(body.get("traceId").asText()).isNotBlank();
        server.verify();
    }

    // ------------------------------------------------------------------ traceId

    @Test
    @DisplayName("MDC 无 traceId 时生成并回写，且与 X-Trace-Id 一致")
    void generatesTraceIdWhenMdcEmpty() {
        assertThat(TraceContext.currentTraceId()).isNull();
        AtomicReference<String> sentTrace = new AtomicReference<>();
        server.expect(request -> sentTrace.set(request.getHeaders().getFirst("X-Trace-Id")))
                .andRespond(withSuccess(okEnvelope(HEALTH_DATA), JSON_UTF8));

        client.health();

        assertThat(sentTrace.get()).matches("^[A-Za-z0-9_-]{8,64}$");
        assertThat(TraceContext.currentTraceId()).isEqualTo(sentTrace.get());
        server.verify();
    }

    // ------------------------------------------------------------------ 错误映射

    @ParameterizedTest(name = "HTTP {0} + code {1} → AiServiceException（不向前端暴露内部错误）")
    @CsvSource({"401, 2010", "401, 2011", "403, 2012"})
    void internalAuthFailures_mapToAiServiceException(int httpStatus, int internalCode) {
        TraceContext.set("trace-auth-0001");
        server.expect(request -> {
            assertThat(request.getHeaders().getFirst("X-Trace-Id")).isEqualTo("trace-auth-0001");
            AiSignatureVerifier.assertSigned(request, SECRET);
        }).andRespond(withStatus(HttpStatus.valueOf(httpStatus))
                .contentType(JSON_UTF8)
                .body("{\"code\":" + internalCode
                        + ",\"message\":\"内部调用校验失败\",\"data\":null,\"traceId\":\"trace-ai-err\"}"));

        AiServiceException ex = assertThrows(AiServiceException.class, () -> client.health());

        assertThat(ex.getInternalCode()).isEqualTo(internalCode);
        assertThat(ex.getHttpStatus()).isEqualTo(httpStatus);
        assertThat(ex.getTraceId()).isEqualTo("trace-ai-err");
        assertThat(ex.signingFailure()).isTrue();
        assertThat(ex.getInternalMessage()).isEqualTo("内部调用校验失败");
        assertThat(ex.toPublicErrorCode()).isEqualTo(ErrorCode.AI_UNAVAILABLE);
        assertThat(ex.getMessage()).doesNotContain("内部调用校验失败");
        server.verify();
    }

    @Test
    @DisplayName("503 + code 7002 → AiServiceException（AI 不可用）")
    void aiUnavailableResponse_mapsToAiServiceException() {
        server.expect(request -> AiSignatureVerifier.assertSigned(request, SECRET))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                        .contentType(JSON_UTF8)
                        .body("{\"code\":7002,\"message\":\"AI 服务暂不可用\",\"data\":null,\"traceId\":\"trace-ai-err\"}"));

        AiServiceException ex = assertThrows(AiServiceException.class, () -> client.health());

        assertThat(ex.getInternalCode()).isEqualTo(ErrorCode.AI_UNAVAILABLE.getCode());
        assertThat(ex.getHttpStatus()).isEqualTo(503);
        assertThat(ex.signingFailure()).isFalse();
        assertThat(ex.toPublicErrorCode()).isEqualTo(ErrorCode.AI_UNAVAILABLE);
        server.verify();
    }

    @Test
    @DisplayName("非 JSON 错误体 → AiServiceException（internalCode 兜底 7001，保留真实 HTTP status）")
    void nonJsonErrorBody_fallsBackToInternalErrorCode() {
        server.expect(request -> AiSignatureVerifier.assertSigned(request, SECRET))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY)
                        .contentType(MediaType.TEXT_HTML)
                        .body("<html>bad gateway</html>"));

        AiServiceException ex = assertThrows(AiServiceException.class, () -> client.health());

        assertThat(ex.getInternalCode()).isEqualTo(ErrorCode.INTERNAL_ERROR.getCode());
        assertThat(ex.getHttpStatus()).isEqualTo(502);
        assertThat(ex.toPublicErrorCode()).isEqualTo(ErrorCode.AI_UNAVAILABLE);
        server.verify();
    }

    @Test
    @DisplayName("200 但 code!=0 → AiServiceException（防御性）")
    void successStatusWithBusinessErrorCode_throws() {
        server.expect(request -> AiSignatureVerifier.assertSigned(request, SECRET))
                .andRespond(withSuccess(
                        "{\"code\":1001,\"message\":\"参数校验失败\",\"data\":null,\"traceId\":\"resp-trace\"}",
                        JSON_UTF8));

        AiServiceException ex = assertThrows(AiServiceException.class, () -> client.health());

        assertThat(ex.getInternalCode()).isEqualTo(ErrorCode.PARAM_INVALID.getCode());
        assertThat(ex.getHttpStatus()).isEqualTo(200);
        server.verify();
    }

    @Test
    @DisplayName("2xx 非 JSON 响应体 → AiServiceException")
    void nonJsonSuccessBody_throwsAiServiceException() {
        server.expect(request -> AiSignatureVerifier.assertSigned(request, SECRET))
                .andRespond(withSuccess("<html>oops</html>", MediaType.TEXT_HTML));

        AiServiceException ex = assertThrows(AiServiceException.class, () -> client.health());

        assertThat(ex.getInternalCode()).isEqualTo(ErrorCode.INTERNAL_ERROR.getCode());
        assertThat(ex.getHttpStatus()).isEqualTo(200);
        server.verify();
    }

    @Test
    @DisplayName("连接失败 → AiServiceUnavailableException（T2.9 可降级捕获）")
    void connectionFailure_mapsToUnavailable() {
        server.expect(request -> AiSignatureVerifier.assertSigned(request, SECRET))
                .andRespond(withException(new ConnectException("Connection refused")));

        AiServiceUnavailableException ex =
                assertThrows(AiServiceUnavailableException.class, () -> client.health());

        assertThat(ex.isTimeout()).isFalse();
        assertThat(ex.getCause()).isInstanceOf(ResourceAccessException.class);
        assertThat(ex.toPublicErrorCode()).isEqualTo(ErrorCode.AI_UNAVAILABLE);
        assertThat(ex.getMessage()).doesNotContain("Connection refused");
        server.verify();
    }

    @Test
    @DisplayName("读超时 → AiServiceUnavailableException（isTimeout=true → AI_DEPENDENCY_TIMEOUT）")
    void timeout_mapsToUnavailable() {
        server.expect(request -> AiSignatureVerifier.assertSigned(request, SECRET))
                .andRespond(withException(new HttpTimeoutException("request timed out")));

        AiServiceUnavailableException ex =
                assertThrows(AiServiceUnavailableException.class, () -> client.health());

        assertThat(ex.isTimeout()).isTrue();
        assertThat(ex.toPublicErrorCode()).isEqualTo(ErrorCode.AI_DEPENDENCY_TIMEOUT);
        assertThat(ex.getMessage()).doesNotContain("timed out");
        server.verify();
    }

    @Test
    @DisplayName("签名密钥未配置 → AiServiceUnavailableException，且不发出请求")
    void missingSigningSecret_throwsUnavailableWithoutRequest() {
        InternalAiProperties properties = new InternalAiProperties(
                BASE_URL, 2000, 5000, CALLER,
                new InternalAiProperties.InternalSign("", ""));
        InternalAiClient unsignedClient = new InternalAiClientImpl(
                RestClient.builder().build(), new InternalSigner("", "", CALLER), objectMapper, properties);

        assertThatThrownBy(unsignedClient::health)
                .isInstanceOf(AiServiceUnavailableException.class)
                .hasMessageNotContaining("secret");
    }

    // ------------------------------------------------------------------ 事务边界

    @Test
    @DisplayName("远程调用客户端不得开启事务（AGENTS §5.1 事务外调用）")
    void clientMustNotOpenTransactions() {
        assertThat(AnnotatedElementUtils.hasAnnotation(InternalAiClientImpl.class, Transactional.class)).isFalse();
        assertThat(Arrays.stream(InternalAiClientImpl.class.getDeclaredMethods())
                .noneMatch(method -> AnnotatedElementUtils.hasAnnotation(method, Transactional.class))).isTrue();
        assertThat(Arrays.stream(InternalAiClient.class.getDeclaredMethods())
                .noneMatch(method -> AnnotatedElementUtils.hasAnnotation(method, Transactional.class))).isTrue();
    }

    // ------------------------------------------------------------------ 超时与日志安全

    @Test
    @DisplayName("真实 JDK RestClient：read 超时生效（禁止无限等待）→ AiServiceUnavailableException(timeout)")
    void realJdkClientRespectsReadTimeout() throws Exception {
        HttpServer httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        httpServer.createContext("/internal/v1/health", exchange -> {
            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] body = okEnvelope(HEALTH_DATA).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
            exchange.sendResponseHeaders(200, body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        httpServer.start();
        try {
            HttpClient httpClient = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofMillis(500))
                    .build();
            JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
            requestFactory.setReadTimeout(Duration.ofMillis(200));
            RestClient timeoutClient = RestClient.builder().requestFactory(requestFactory).build();
            InternalAiProperties properties = new InternalAiProperties(
                    "http://127.0.0.1:" + httpServer.getAddress().getPort(), 500, 200, CALLER,
                    new InternalAiProperties.InternalSign(SECRET, ""));
            InternalAiClient timedClient = new InternalAiClientImpl(
                    timeoutClient, new InternalSigner(SECRET, "", CALLER), objectMapper, properties);

            AiServiceUnavailableException ex =
                    assertThrows(AiServiceUnavailableException.class, timedClient::health);

            assertThat(ex.isTimeout()).isTrue();
            assertThat(ex.toPublicErrorCode()).isEqualTo(ErrorCode.AI_DEPENDENCY_TIMEOUT);
        } finally {
            httpServer.stop(0);
        }
    }

    @Test
    @DisplayName("日志只含 traceId/路径/耗时/状态：不打印 secret、完整签名、请求/响应 body")
    void logsNeverLeakSecretSignatureOrBody() {
        Logger logger = (Logger) LoggerFactory.getLogger(InternalAiClientImpl.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            TraceContext.set("trace-log-0001");
            AtomicReference<String> signature = new AtomicReference<>();
            AtomicReference<String> sentBody = new AtomicReference<>();
            server.expect(request -> {
                signature.set(request.getHeaders().getFirst("X-Internal-Sign"));
                sentBody.set(new String(((MockClientHttpRequest) request).getBodyAsBytes(),
                        java.nio.charset.StandardCharsets.UTF_8));
                AiSignatureVerifier.assertSigned(request, SECRET);
            }).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                    .contentType(JSON_UTF8)
                    .body("{\"code\":7002,\"message\":\"AI 服务暂不可用\",\"data\":null,"
                            + "\"traceId\":\"trace-log-0001\"}"));

            String sensitiveQuery = "敏感的用户提问内容";
            assertThrows(AiServiceException.class, () -> client.ragSearch(
                    new RagSearchCommand(20001L, sensitiveQuery, 5, 40, true)));

            String logs = appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .collect(Collectors.joining("\n"));
            assertThat(logs).contains("trace-log-0001").contains("/internal/v1/rag/search");
            assertThat(logs).doesNotContain(SECRET);
            assertThat(logs).doesNotContain(signature.get());
            assertThat(logs).doesNotContain(sensitiveQuery);
            assertThat(sentBody.get()).contains(sensitiveQuery);
            server.verify();
        } finally {
            logger.detachAppender(appender);
        }
    }

    // ------------------------------------------------------------------ chat（M2 T2.9 §11.1）

    private static final String CHAT_DATA = """
            {"answer":"Spring 事务传播级别见第一章 [90001#0]。",
             "citations":[{"documentId":90001,"chunkId":900011,"courseId":20001,
                            "title":"Spring Boot 核心机制.pdf","similarity":0.87,"snippet":"事务传播级别..."}],
             "confidence":0.82,"fallback":false,"fallbackType":"NONE","faqs":[],
             "model":"qwen-plus","latencyMs":1650,"sessionId":"sess-1"}
            """.replace("\n", "");

    @Test
    @DisplayName("chat：POST 签名 + 请求体字段（traceId/userId/question/courseId/accessibleCourseIds/model/sessionId）+ 解析响应")
    void chat_postsSignedBodyAndParsesResult() throws Exception {
        TraceContext.set("trace-chat-0001");
        AtomicReference<byte[]> captured = new AtomicReference<>();
        server.expect(request -> {
            assertThat(request.getMethod()).isEqualTo(HttpMethod.POST);
            assertThat(request.getURI().toString()).isEqualTo(BASE_URL + "/internal/v1/chat");
            assertThat(request.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
            captured.set(((MockClientHttpRequest) request).getBodyAsBytes());
            AiSignatureVerifier.assertSigned(request, SECRET);
        }).andRespond(withSuccess(okEnvelope(CHAT_DATA), JSON_UTF8));

        AiChatResult result = client.chat(new AiChatCommand(
                10001L, "Spring 事务怎么用", 20001L, List.of(20001L, 20002L), "qwen-plus", "sess-1"));

        assertThat(result.answer()).isEqualTo("Spring 事务传播级别见第一章 [90001#0]。");
        assertThat(result.citations()).hasSize(1);
        assertThat(result.citations().get(0).documentId()).isEqualTo(90001L);
        assertThat(result.citations().get(0).chunkId()).isEqualTo(900011L);
        assertThat(result.citations().get(0).courseId()).isEqualTo(20001L);
        assertThat(result.citations().get(0).similarity()).isEqualByComparingTo("0.87");
        assertThat(result.confidence()).isEqualByComparingTo("0.82");
        assertThat(result.fallback()).isFalse();
        assertThat(result.fallbackType()).isEqualTo(com.campuslearn.common.enums.FallbackType.NONE);
        assertThat(result.faqs()).isEmpty();
        assertThat(result.circuitState()).isNull();
        assertThat(result.model()).isEqualTo("qwen-plus");
        assertThat(result.latencyMs()).isEqualTo(1650);
        assertThat(result.sessionId()).isEqualTo("sess-1");

        JsonNode body = objectMapper.readTree(captured.get());
        assertThat(body.get("traceId").asText()).isEqualTo("trace-chat-0001");
        assertThat(body.get("userId").asLong()).isEqualTo(10001L);
        assertThat(body.get("question").asText()).isEqualTo("Spring 事务怎么用");
        assertThat(body.get("courseId").asLong()).isEqualTo(20001L);
        assertThat(body.get("accessibleCourseIds")).hasSize(2);
        assertThat(body.get("accessibleCourseIds").get(0).asLong()).isEqualTo(20001L);
        assertThat(body.get("accessibleCourseIds").get(1).asLong()).isEqualTo(20002L);
        assertThat(body.get("model").asText()).isEqualTo("qwen-plus");
        assertThat(body.get("sessionId").asText()).isEqualTo("sess-1");
        server.verify();
    }

    @Test
    @DisplayName("chat：可选字段缺省（courseId/model/sessionId 为 null）时不进入请求体，accessibleCourseIds 必带")
    void chat_omitsOptionalNullFields() throws Exception {
        TraceContext.set("trace-chat-0002");
        AtomicReference<byte[]> captured = new AtomicReference<>();
        server.expect(request -> {
            captured.set(((MockClientHttpRequest) request).getBodyAsBytes());
            AiSignatureVerifier.assertSigned(request, SECRET);
        }).andRespond(withSuccess(okEnvelope(CHAT_DATA), JSON_UTF8));

        client.chat(new AiChatCommand(10001L, "课程里讲了什么", null, List.of(20001L), null, null));

        JsonNode body = objectMapper.readTree(captured.get());
        assertThat(body.get("traceId").asText()).isEqualTo("trace-chat-0002");
        assertThat(body.has("courseId")).isFalse();
        assertThat(body.has("model")).isFalse();
        assertThat(body.has("sessionId")).isFalse();
        assertThat(body.get("accessibleCourseIds")).hasSize(1);
        server.verify();
    }

    @Test
    @DisplayName("chat：ai-service 低置信 FAQ 兜底结构解析（fallbackType=FAQ + faqs[]）")
    void chat_parsesFaqFallback() {
        server.expect(request -> AiSignatureVerifier.assertSigned(request, SECRET))
                .andRespond(withSuccess(okEnvelope("""
                        {"answer":"未找到可靠内容，建议联系教师","citations":[],"confidence":0.21,
                         "fallback":true,"fallbackType":"FAQ",
                         "faqs":[{"faqId":7,"question":"怎么联系老师","answer":"课程页咨询教师"}],
                         "model":null,"latencyMs":12,"sessionId":null}
                        """.replace("\n", "")), JSON_UTF8));

        AiChatResult result = client.chat(new AiChatCommand(10001L, "怎么联系老师", null, List.of(20001L), null, null));

        assertThat(result.fallback()).isTrue();
        assertThat(result.fallbackType()).isEqualTo(com.campuslearn.common.enums.FallbackType.FAQ);
        assertThat(result.faqs()).hasSize(1);
        assertThat(result.faqs().get(0).faqId()).isEqualTo(7L);
        assertThat(result.citations()).isEmpty();
        assertThat(result.model()).isNull();
        server.verify();
    }

    @Test
    @DisplayName("chat：503 + 7002 → AiServiceException（T2.9 据此降级 AI_BUSY，不向前端暴露内部错误码）")
    void chat_aiUnavailable7002_mapsToAiServiceException() {
        server.expect(request -> AiSignatureVerifier.assertSigned(request, SECRET))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                        .contentType(JSON_UTF8)
                        .body("{\"code\":7002,\"message\":\"AI 服务暂不可用\",\"data\":null,"
                                + "\"traceId\":\"trace-ai-chat-err\"}"));

        AiServiceException ex = assertThrows(AiServiceException.class,
                () -> client.chat(new AiChatCommand(10001L, "q", null, List.of(20001L), null, null)));

        assertThat(ex.getInternalCode()).isEqualTo(ErrorCode.AI_UNAVAILABLE.getCode());
        assertThat(ex.getHttpStatus()).isEqualTo(503);
        assertThat(ex.toPublicErrorCode()).isEqualTo(ErrorCode.AI_UNAVAILABLE);
        server.verify();
    }

    @Test
    @DisplayName("chat：503 + 7003 → AiServiceException（toPublicErrorCode=AI_DEPENDENCY_TIMEOUT）")
    void chat_dependencyTimeout7003_mapsToAiDependencyTimeout() {
        server.expect(request -> AiSignatureVerifier.assertSigned(request, SECRET))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                        .contentType(JSON_UTF8)
                        .body("{\"code\":7003,\"message\":\"依赖服务超时\",\"data\":null,"
                                + "\"traceId\":\"trace-ai-chat-err\"}"));

        AiServiceException ex = assertThrows(AiServiceException.class,
                () -> client.chat(new AiChatCommand(10001L, "q", null, List.of(20001L), null, null)));

        assertThat(ex.getInternalCode()).isEqualTo(ErrorCode.AI_DEPENDENCY_TIMEOUT.getCode());
        assertThat(ex.toPublicErrorCode()).isEqualTo(ErrorCode.AI_DEPENDENCY_TIMEOUT);
        server.verify();
    }

    @Test
    @DisplayName("chat：连接失败 → AiServiceUnavailableException（上层降级 AI_BUSY）")
    void chat_connectionFailure_mapsToUnavailable() {
        server.expect(request -> AiSignatureVerifier.assertSigned(request, SECRET))
                .andRespond(withException(new ConnectException("Connection refused")));

        AiServiceUnavailableException ex = assertThrows(AiServiceUnavailableException.class,
                () -> client.chat(new AiChatCommand(10001L, "q", null, List.of(20001L), null, null)));

        assertThat(ex.isTimeout()).isFalse();
        assertThat(ex.getMessage()).doesNotContain("Connection refused");
        server.verify();
    }

    @Test
    @DisplayName("chat 失败日志：出站请求体含 question 明文，但日志只含 traceId/路径/状态，不含 question/secret/签名")
    void chat_logsNeverLeakQuestionOrCredentialsOnFailure() {
        Logger logger = (Logger) LoggerFactory.getLogger(InternalAiClientImpl.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            TraceContext.set("trace-chat-log-0001");
            AtomicReference<String> sentBody = new AtomicReference<>();
            server.expect(request -> {
                sentBody.set(new String(((MockClientHttpRequest) request).getBodyAsBytes(),
                        java.nio.charset.StandardCharsets.UTF_8));
                AiSignatureVerifier.assertSigned(request, SECRET);
            }).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                    .contentType(JSON_UTF8)
                    .body("{\"code\":7002,\"message\":\"AI 服务暂不可用\",\"data\":null,"
                            + "\"traceId\":\"trace-chat-log-0001\"}"));

            String sensitiveQuestion = "我的密码P@ssw0rd，token=sk-live-secret-ABC";
            assertThrows(AiServiceException.class, () -> client.chat(
                    new AiChatCommand(10001L, sensitiveQuestion, null, List.of(20001L), null, null)));

            String logs = appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .collect(Collectors.joining("\n"));
            assertThat(logs).contains("trace-chat-log-0001").contains("/internal/v1/chat");
            assertThat(logs).doesNotContain(sensitiveQuestion);
            assertThat(logs).doesNotContain("P@ssw0rd");
            assertThat(logs).doesNotContain("sk-live-secret-ABC");
            assertThat(logs).doesNotContain(SECRET);
            assertThat(sentBody.get()).contains(sensitiveQuestion);
            server.verify();
        } finally {
            logger.detachAppender(appender);
            TraceContext.clear();
        }
    }

    // ------------------------------------------------------------------ helpers

    private static String okEnvelope(String dataJson) {
        return "{\"code\":0,\"message\":\"OK\",\"data\":" + dataJson + ",\"traceId\":\"resp-trace\"}";
    }
}

package com.campuslearn.ai.client;

import com.campuslearn.ai.config.InternalAiProperties;
import com.campuslearn.ai.dto.AiChatCommand;
import com.campuslearn.ai.dto.AiChatResult;
import com.campuslearn.ai.dto.AiHealth;
import com.campuslearn.ai.dto.CourseStatusCommand;
import com.campuslearn.ai.dto.CourseStatusResult;
import com.campuslearn.ai.dto.FaqCreateCommand;
import com.campuslearn.ai.dto.FaqCreatedResult;
import com.campuslearn.ai.dto.FaqDeletedResult;
import com.campuslearn.ai.dto.FaqListResult;
import com.campuslearn.ai.dto.FaqPageResult;
import com.campuslearn.ai.dto.FaqUpdateCommand;
import com.campuslearn.ai.dto.FaqUpdatedResult;
import com.campuslearn.ai.dto.LowConfidenceQueryCommand;
import com.campuslearn.ai.dto.LowConfidenceQueryPageResult;
import com.campuslearn.ai.dto.QualityMetricsCommand;
import com.campuslearn.ai.dto.QualityMetricsResult;
import com.campuslearn.ai.dto.RagDocumentDeleteResult;
import com.campuslearn.ai.dto.RagIngestCommand;
import com.campuslearn.ai.dto.RagIngestResult;
import com.campuslearn.ai.dto.RagIngestTask;
import com.campuslearn.ai.dto.RagSearchCommand;
import com.campuslearn.ai.dto.RagSearchResult;
import com.campuslearn.ai.dto.RecommendRerankCommand;
import com.campuslearn.ai.dto.RecommendRerankResult;
import com.campuslearn.ai.exception.AiServiceException;
import com.campuslearn.ai.exception.AiServiceUnavailableException;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.trace.TraceContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * {@link InternalAiClient} 的 RestClient 实现（Spring Boot 3.3 / Spring Framework 6.1）。
 *
 * <p>设计要点：
 * <ol>
 *   <li><b>每次请求自动签名</b>：先序列化出最终 body 原始字节，再按 {@code Implements.md} §2.1
 *       用同一份字节计算 sha256 与 HMAC，最后把四个 {@code X-Internal-*} 头发给 ai-service——
 *       签名覆盖的正是线上字节，不存在"签名后重新编码"的偏差；</li>
 *   <li><b>traceId</b>：从 {@link TraceContext}（MDC）读取；缺失时生成并回写 MDC，同时写入
 *       {@code X-Trace-Id} 头与 POST body 的 {@code traceId} 字段（契约 §11 通用约定）；</li>
 *   <li><b>错误映射</b>：非 2xx 且响应为统一包裹时解析 {@code code/message/traceId} 抛
 *       {@link AiServiceException}；网络异常/超时/密钥缺失抛 {@link AiServiceUnavailableException}
 *       （两者的 {@code getMessage()} 均为通用文案，内部细节只进日志）；</li>
 *   <li><b>事务边界</b>：本类刻意不加 {@code @Transactional}、也不在方法内开启事务——
 *       AGENTS §5.1 要求跨服务调用在事务提交后执行，由调用方（T2.9/T2.11）保证；</li>
 *   <li><b>日志</b>：只记录 method/path/traceId/耗时/状态，<b>不记录 secret、完整签名与请求/响应 body</b>
 *       （query 可能是用户提问，不落明文日志）。</li>
 * </ol>
 *
 * <p>不做自动重试：契约 §11 通用约定规定仅幂等 GET 与明确可重试的 5xx/7003 才可重试，
 * 且 1001/2010/2011/2012 禁止重试；重试策略由上层按调用语义决定。
 */
@Slf4j
public class InternalAiClientImpl implements InternalAiClient {

    private static final String RAG_INGEST = "/internal/v1/rag/ingest";
    private static final String RAG_SEARCH = "/internal/v1/rag/search";
    private static final String RAG_DOCUMENTS = "/internal/v1/rag/documents/";
    private static final String RAG_COURSE_STATUS = "/internal/v1/rag/course-status";
    private static final String FAQ = "/internal/v1/faq";
    private static final String CHAT = "/internal/v1/chat";
    private static final String RECOMMEND_RERANK = "/internal/v1/recommend/rerank";
    private static final String QUALITY_LOW_CONFIDENCE = "/internal/v1/quality/low-confidence";
    private static final String QUALITY_METRICS = "/internal/v1/quality/metrics";
    private static final String HEALTH = "/internal/v1/health";

    private static final byte[] EMPTY_BODY = new byte[0];
    private static final String TRACE_ID_FIELD = "traceId";

    private final RestClient restClient;
    private final InternalSigner signer;
    private final ObjectMapper objectMapper;
    private final String baseUrl;

    public InternalAiClientImpl(RestClient restClient,
                                InternalSigner signer,
                                ObjectMapper objectMapper,
                                InternalAiProperties properties) {
        this.restClient = Objects.requireNonNull(restClient, "restClient");
        this.signer = Objects.requireNonNull(signer, "signer");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.baseUrl = Objects.requireNonNull(properties, "properties").baseUrl();
    }

    @Override
    public AiHealth health() {
        return execute(HttpMethod.GET, HEALTH, Map.of(), null, AiHealth.class);
    }

    @Override
    public AiChatResult chat(AiChatCommand command) {
        return execute(HttpMethod.POST, CHAT, Map.of(),
                Objects.requireNonNull(command, "command"), AiChatResult.class);
    }

    @Override
    public RecommendRerankResult recommendRerank(RecommendRerankCommand command) {
        return execute(HttpMethod.POST, RECOMMEND_RERANK, Map.of(),
                Objects.requireNonNull(command, "command"), RecommendRerankResult.class);
    }

    @Override
    public RagIngestResult ragIngest(RagIngestCommand command) {
        return execute(HttpMethod.POST, RAG_INGEST, Map.of(), command, RagIngestResult.class);
    }

    @Override
    public RagIngestTask ragIngestStatus(String taskId) {
        Objects.requireNonNull(taskId, "taskId");
        if (taskId.isBlank()) {
            throw new IllegalArgumentException("taskId must not be blank");
        }
        return execute(HttpMethod.GET, RAG_INGEST + "/" + InternalSigner.queryEncode(taskId),
                Map.of(), null, RagIngestTask.class);
    }

    @Override
    public RagSearchResult ragSearch(RagSearchCommand command) {
        return execute(HttpMethod.POST, RAG_SEARCH, Map.of(), command, RagSearchResult.class);
    }

    @Override
    public RagDocumentDeleteResult deleteRagDocument(long documentId) {
        return execute(HttpMethod.DELETE, RAG_DOCUMENTS + documentId, Map.of(), null,
                RagDocumentDeleteResult.class);
    }

    @Override
    public CourseStatusResult ragCourseStatus(long courseId, boolean onShelf) {
        return execute(HttpMethod.POST, RAG_COURSE_STATUS, Map.of(),
                new CourseStatusCommand(courseId, onShelf), CourseStatusResult.class);
    }

    @Override
    public FaqListResult listFaq(Long courseId) {
        Map<String, String> queryParams = new LinkedHashMap<>();
        if (courseId != null) {
            queryParams.put("courseId", Long.toString(courseId));
        }
        return execute(HttpMethod.GET, FAQ, queryParams, null, FaqListResult.class);
    }

    @Override
    public FaqPageResult listFaqPage(Long courseId, Boolean enabled, int page, int pageSize) {
        Map<String, String> queryParams = new LinkedHashMap<>();
        if (courseId != null) {
            queryParams.put("courseId", Long.toString(courseId));
        }
        if (enabled != null) {
            queryParams.put("enabled", Boolean.toString(enabled));
        }
        queryParams.put("page", Integer.toString(page));
        queryParams.put("pageSize", Integer.toString(pageSize));
        return execute(HttpMethod.GET, FAQ, queryParams, null, FaqPageResult.class);
    }

    @Override
    public FaqCreatedResult createFaq(FaqCreateCommand command) {
        return execute(HttpMethod.POST, FAQ, Map.of(),
                Objects.requireNonNull(command, "command"), FaqCreatedResult.class);
    }

    @Override
    public FaqUpdatedResult updateFaq(long faqId, FaqUpdateCommand command) {
        Objects.requireNonNull(command, "command");
        return execute(HttpMethod.PUT, FAQ + "/" + faqId, Map.of(), command, FaqUpdatedResult.class);
    }

    @Override
    public FaqDeletedResult deleteFaq(long faqId) {
        return execute(HttpMethod.DELETE, FAQ + "/" + faqId, Map.of(), null, FaqDeletedResult.class);
    }

    @Override
    public LowConfidenceQueryPageResult lowConfidenceQueries(LowConfidenceQueryCommand command) {
        Objects.requireNonNull(command, "command");
        Map<String, String> queryParams = new LinkedHashMap<>();
        if (command.from() != null) {
            queryParams.put("from", command.from());
        }
        if (command.to() != null) {
            queryParams.put("to", command.to());
        }
        if (command.courseId() != null) {
            queryParams.put("courseId", Long.toString(command.courseId()));
        }
        if (command.fallbackType() != null) {
            queryParams.put("fallbackType", command.fallbackType().name());
        }
        queryParams.put("page", Integer.toString(command.page()));
        queryParams.put("pageSize", Integer.toString(command.pageSize()));
        return execute(HttpMethod.GET, QUALITY_LOW_CONFIDENCE, queryParams, null,
                LowConfidenceQueryPageResult.class);
    }

    @Override
    public QualityMetricsResult qualityMetrics(QualityMetricsCommand command) {
        Objects.requireNonNull(command, "command");
        Map<String, String> queryParams = new LinkedHashMap<>();
        if (command.from() != null) {
            queryParams.put("from", command.from());
        }
        if (command.to() != null) {
            queryParams.put("to", command.to());
        }
        if (command.granularity() != null) {
            queryParams.put("granularity", command.granularity());
        }
        return execute(HttpMethod.GET, QUALITY_METRICS, queryParams, null, QualityMetricsResult.class);
    }

    // ------------------------------------------------------------------ request pipeline

    private <T> T execute(HttpMethod method, String path, Map<String, String> queryParams,
                          Object command, Class<T> dataType) {
        String traceId = currentOrGeneratedTraceId();
        String queryString = InternalSigner.canonicalQueryString(queryParams);
        byte[] body = command == null ? EMPTY_BODY : serializeWithTraceId(command, traceId);

        // 先签名再发请求：签名覆盖最终 body 字节与最终 query 串。
        InternalSigner.SignedHeaders signedHeaders = signer.sign(method.name(), path, queryString, body);
        URI uri = resolveUri(path, queryString);

        long startNanos = System.nanoTime();
        byte[] responseBytes;
        try {
            RestClient.RequestBodySpec request = restClient.method(method)
                    .uri(uri)
                    .header(TraceContext.HEADER, traceId)
                    .header(InternalSigner.HEADER_SIGN, signedHeaders.sign())
                    .header(InternalSigner.HEADER_TIMESTAMP, signedHeaders.timestamp())
                    .header(InternalSigner.HEADER_NONCE, signedHeaders.nonce())
                    .header(InternalSigner.HEADER_CALLER, signedHeaders.caller());
            if (body.length > 0) {
                request = request.contentType(MediaType.APPLICATION_JSON).body(body);
            }
            responseBytes = request.retrieve().body(byte[].class);
        } catch (RestClientResponseException ex) {
            throw translateErrorResponse(ex, method, path, traceId, elapsedMillis(startNanos));
        } catch (RestClientException ex) {
            throw translateTransportFailure(ex, method, path, traceId, elapsedMillis(startNanos));
        }

        T data = decodeSuccess(responseBytes, dataType, method, path, traceId, elapsedMillis(startNanos));
        if (log.isDebugEnabled()) {
            log.debug("ai-service 调用成功 method={} path={} traceId={} costMs={}",
                    method, path, traceId, elapsedMillis(startNanos));
        }
        return data;
    }

    /**
     * 序列化请求体并把 traceId 注入 body 顶层字段（契约 §11：POST/PUT 请求体 traceId 必填）。
     */
    private byte[] serializeWithTraceId(Object command, String traceId) {
        JsonNode tree;
        try {
            tree = objectMapper.valueToTree(command);
        } catch (IllegalArgumentException e) {
            throw new AiServiceException(ErrorCode.INTERNAL_ERROR.getCode(), 0, traceId,
                    "内部请求体无法序列化", e);
        }
        if (!(tree instanceof ObjectNode objectNode)) {
            throw new AiServiceException(ErrorCode.INTERNAL_ERROR.getCode(), 0, traceId,
                    "内部请求体必须是 JSON 对象");
        }
        objectNode.put(TRACE_ID_FIELD, traceId);
        try {
            return objectMapper.writeValueAsBytes(objectNode);
        } catch (JsonProcessingException e) {
            throw new AiServiceException(ErrorCode.INTERNAL_ERROR.getCode(), 0, traceId,
                    "内部请求体序列化失败", e);
        }
    }

    /**
     * 解析 2xx 统一包裹；{@code code != 0} 视为业务失败（防御分支，正常契约下 2xx 即 code=0）。
     */
    private <T> T decodeSuccess(byte[] responseBytes, Class<T> dataType, HttpMethod method,
                                String path, String traceId, long costMillis) {
        if (responseBytes == null || responseBytes.length == 0) {
            log.warn("ai-service 响应体为空 method={} path={} traceId={} costMs={}",
                    method, path, traceId, costMillis);
            throw new AiServiceException(ErrorCode.INTERNAL_ERROR.getCode(), 200, traceId, "响应体为空");
        }
        ApiEnvelope<T> envelope;
        try {
            JavaType envelopeType = objectMapper.getTypeFactory()
                    .constructParametricType(ApiEnvelope.class, dataType);
            envelope = objectMapper.readValue(responseBytes, envelopeType);
        } catch (IOException e) {
            log.warn("ai-service 响应解析失败 method={} path={} traceId={} costMs={}",
                    method, path, traceId, costMillis);
            throw new AiServiceException(ErrorCode.INTERNAL_ERROR.getCode(), 200, traceId,
                    "响应体不是合法 JSON", e);
        }
        if (envelope == null) {
            throw new AiServiceException(ErrorCode.INTERNAL_ERROR.getCode(), 200, traceId, "响应体为空");
        }
        if (envelope.code() != ErrorCode.OK.getCode()) {
            String responseTraceId = isBlank(envelope.traceId()) ? traceId : envelope.traceId();
            log.warn("ai-service 业务失败 method={} path={} traceId={} code={} costMs={}",
                    method, path, responseTraceId, envelope.code(), costMillis);
            throw new AiServiceException(envelope.code(), 200, responseTraceId, envelope.message());
        }
        return envelope.data();
    }

    /**
     * 非 2xx：响应为统一包裹时解析 code/message/traceId；解析不了则以 7001 兜底（保留真实 HTTP status）。
     */
    private AiServiceException translateErrorResponse(RestClientResponseException ex, HttpMethod method,
                                                      String path, String traceId, long costMillis) {
        int httpStatus = ex.getStatusCode().value();
        ErrorPayload payload = parseErrorPayload(ex.getResponseBodyAsByteArray());
        String responseTraceId = isBlank(payload.traceId()) ? traceId : payload.traceId();
        int internalCode = payload.code() == null ? ErrorCode.INTERNAL_ERROR.getCode() : payload.code();
        log.warn("ai-service 调用失败 method={} path={} status={} code={} traceId={} costMs={}",
                method, path, httpStatus, internalCode, responseTraceId, costMillis);
        return new AiServiceException(internalCode, httpStatus, responseTraceId, payload.message(), ex);
    }

    /**
     * 网络异常/超时：统一转 {@link AiServiceUnavailableException}，供 T2.9 降级捕获。
     */
    private AiServiceUnavailableException translateTransportFailure(RestClientException ex, HttpMethod method,
                                                                    String path, String traceId, long costMillis) {
        log.warn("ai-service 不可达 method={} path={} traceId={} timeout={} costMs={} cause={}",
                method, path, traceId, AiServiceUnavailableException.isTimeoutCause(ex),
                costMillis, ex.getClass().getSimpleName());
        return AiServiceUnavailableException.networkFailure(method + " " + path, ex);
    }

    private ErrorPayload parseErrorPayload(byte[] responseBody) {
        if (responseBody == null || responseBody.length == 0) {
            return ErrorPayload.UNKNOWN;
        }
        try {
            JsonNode node = objectMapper.readTree(responseBody);
            if (node == null || !node.isObject()) {
                return ErrorPayload.UNKNOWN;
            }
            Integer code = node.hasNonNull("code") ? node.get("code").asInt() : null;
            String message = node.hasNonNull("message") ? node.get("message").asText() : null;
            String traceId = node.hasNonNull(TRACE_ID_FIELD) ? node.get(TRACE_ID_FIELD).asText() : null;
            return new ErrorPayload(code, message, traceId);
        } catch (IOException e) {
            // 非 JSON 错误响应（如网关 HTML）：忽略细节，调用方按 7001 兜底；不记录 body（可能含敏感信息）。
            log.debug("ai-service 错误响应不是统一 JSON 包裹，按 7001 兜底");
            return ErrorPayload.UNKNOWN;
        }
    }

    private URI resolveUri(String path, String queryString) {
        String url = baseUrl + path + (queryString.isEmpty() ? "" : "?" + queryString);
        try {
            return URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("app.ai.base-url 非法，无法构造内部请求 URI：" + baseUrl, e);
        }
    }

    /**
     * 取当前 traceId；缺失时生成并回写 MDC，保证出站请求、业务日志、ai-service 日志三方可串联（AC-M2-09）。
     */
    private static String currentOrGeneratedTraceId() {
        String traceId = TraceContext.currentTraceId();
        if (isBlank(traceId)) {
            traceId = TraceContext.normalizeOrGenerate(null);
            TraceContext.set(traceId);
        }
        return traceId;
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * 错误响应中可安全用于排查的字段（§1.3 统一错误体）。
     */
    private record ErrorPayload(Integer code, String message, String traceId) {

        private static final ErrorPayload UNKNOWN = new ErrorPayload(null, null, null);
    }
}

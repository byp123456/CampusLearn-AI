package com.campuslearn.ai.chat;

import com.campuslearn.ai.chat.api.dto.ChatAnswerResponse;
import com.campuslearn.ai.chat.api.dto.ChatCitation;
import com.campuslearn.ai.chat.api.dto.ChatFaqItem;
import com.campuslearn.ai.chat.api.dto.ChatRequest;
import com.campuslearn.ai.chat.cache.LowConfidenceCache;
import com.campuslearn.ai.chat.cache.LowConfidenceCacheEntry;
import com.campuslearn.ai.chat.citation.CitationParser;
import com.campuslearn.ai.chat.intent.ConsultationIntentDetector;
import com.campuslearn.ai.chat.prompt.ChatPromptBuilder;
import com.campuslearn.ai.chat.quality.LowConfidenceQueryRecord;
import com.campuslearn.ai.chat.quality.LowConfidenceQueryRepository;
import com.campuslearn.ai.chat.quality.QuerySanitizer;
import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.config.AiProperties;
import com.campuslearn.ai.fallback.FallbackTexts;
import com.campuslearn.ai.fallback.FallbackType;
import com.campuslearn.ai.fallback.FaqEntry;
import com.campuslearn.ai.fallback.FaqFallbackService;
import com.campuslearn.ai.rag.retrieval.RagRetriever;
import com.campuslearn.ai.rag.retrieval.RetrievalQuery;
import com.campuslearn.ai.rag.retrieval.RetrievedChunk;
import com.campuslearn.ai.rag.retrieval.Similarity;
import com.campuslearn.ai.resilience.AiResilience;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;

/**
 * 答疑编排服务（T2.6/T2.7/T2.8，Spec §8.2/§8.3/§8.4/§8.5）：
 *
 * <pre>
 * 1. 参数校验（question 1–1000 / traceId / accessibleCourseIds 非空 / courseId ⊆ accessible → 1001）
 * 2. 咨询/服务意图（T2.14）：N 集课程咨询类问题在检索/模型前直接 FAQ 兜底（FAQ 空则 NONE + 未找到），
 *    citations=[]；不命中则继续原 RAG 流程（P 集 0 误判由单测锁定）
 * 3. 低置信缓存（T2.7；M2 G5 MAJ-06）：校验后、embedding/检索之前查 Redis；命中直接返回兜底
 *    （不调检索/模型），新 traceId/latencyMs 按本次计时；key 含课程作用域——有 courseId 用 courseId，
 *    无 courseId 用 {@code global:{sha256(sorted distinct accessibleCourseIds) 前16hex}}，不同可访问范围不共享
 * 4. 检索（query embedding 经 dashscope-embedding 熔断器；courseId 限定单课程，否则多课程范围）
 * 5. 低置信（top1 &lt; 阈值）或检索失败 → 不调用模型，FAQ 兜底（课程级→全局）→ 无 FAQ 用通用文案；
 *    首次低置信路径写 Redis 缓存 + low_confidence_queries 质量数据（失败只 warn）
 * 6. prompt（system 强制引用 + context 编号）→ ChatModel（经 dashscope-chat 熔断器；模型名/温度配置化）
 * 7. 引用强制校验：answer 必须包含检索 chunk 的 [documentId#chunkNo]，否则兜底
 * 8. 模型异常/超时/熔断 → 200 兜底（FAQ/NONE）+ circuitState=OPEN（熔断降级），不向前抛裸异常
 * 9. confidence=round(top1,2)、citations=被引用 chunk（按答案顺序去重）、model/latencyMs 回显
 * </pre>
 *
 * <p>日志（Spec §8.6）：traceId / queryHash（sha256，不打印 question 明文）/ topK / 阈值 /
 * topSimilarity / fallbackType / circuitState / latencyMs；不记录密钥。
 */
@Slf4j
@Service
public class ChatService {

    /** 契约 §6.1：question 1–1000。 */
    public static final int MAX_QUESTION_LENGTH = 1000;
    /** 契约 §11 通用约定：traceId/model/sessionId ≤64。 */
    public static final int MAX_ID_LENGTH = 64;
    /** citations.snippet 截断长度（避免整段回传前端）。 */
    private static final int CITATION_SNIPPET_MAX_CHARS = 200;

    private final RagRetriever ragRetriever;
    private final ChatModel chatModel;
    private final ChatPromptBuilder promptBuilder;
    private final ConsultationIntentDetector consultationIntentDetector;
    private final CitationParser citationParser;
    private final FaqFallbackService faqFallbackService;
    private final AiProperties aiProperties;
    private final LowConfidenceCache lowConfidenceCache;
    private final LowConfidenceQueryRepository lowConfidenceQueryRepository;
    private final AiResilience aiResilience;
    private final AiChatMetrics aiChatMetrics;

    public ChatService(RagRetriever ragRetriever,
                       ChatModel chatModel,
                       ChatPromptBuilder promptBuilder,
                       ConsultationIntentDetector consultationIntentDetector,
                       CitationParser citationParser,
                       FaqFallbackService faqFallbackService,
                       AiProperties aiProperties,
                       LowConfidenceCache lowConfidenceCache,
                       LowConfidenceQueryRepository lowConfidenceQueryRepository,
                       AiResilience aiResilience,
                       AiChatMetrics aiChatMetrics) {
        this.ragRetriever = ragRetriever;
        this.chatModel = chatModel;
        this.promptBuilder = promptBuilder;
        this.consultationIntentDetector = consultationIntentDetector;
        this.citationParser = citationParser;
        this.faqFallbackService = faqFallbackService;
        this.aiProperties = aiProperties;
        this.lowConfidenceCache = lowConfidenceCache;
        this.lowConfidenceQueryRepository = lowConfidenceQueryRepository;
        this.aiResilience = aiResilience;
        this.aiChatMetrics = aiChatMetrics;
    }

    /**
     * 执行答疑编排（同步非流式，P0）。
     *
     * @throws BizException {@code 1001} 参数非法（不触发缓存/检索/模型）
     */
    public ChatAnswerResponse chat(ChatRequest request) {
        // M3 T3.7 质量台 §11.9.2：chatTotal 计数口径为「进入 chat 的次数」（含参数校验失败；
        // 自进程启动累计，非区间计数），故在参数校验前打点。
        aiChatMetrics.recordChat();
        long startNanos = System.nanoTime();
        try {
            return doChat(request, startNanos);
        } finally {
            // 指标：所有返回/异常路径统一记录答疑时延（契约 §12.2 ai_chat_latency_seconds）
            aiChatMetrics.recordLatency(System.nanoTime() - startNanos);
        }
    }

    private ChatAnswerResponse doChat(ChatRequest request, long startNanos) {
        validate(request);

        String traceId = request.traceId();
        String question = request.question();
        String queryHash = QuerySanitizer.hash(question);
        List<Long> accessible = distinctCourseIds(request.accessibleCourseIds());
        List<Long> retrievalScope = request.courseId() != null
                ? List.of(request.courseId())
                : accessible;
        int topK = aiProperties.getRag().getTopK();
        int efSearch = aiProperties.getRag().getEfSearch();
        double threshold = aiProperties.getRag().getSimilarityThreshold();

        // 1) T2.14 咨询/服务意图：课程咨询类问题（N 集）无知识库语料支撑，检索/模型前直接 FAQ 兜底，
        //    禁止模型对「购买承诺/课程定位/资源获取」类问题编造；不写低置信缓存/质量台（非低置信信号）。
        //    P 集技术问答不命中 → 原 RAG 流程保持不变（0 误判由 ConsultationIntentDetectorTest 锁定）。
        if (consultationIntentDetector.isConsultation(question)) {
            return fallback(request, accessible, 0.0d, startNanos, traceId, queryHash, topK, threshold,
                    FallbackCause.CONSULTATION, null, null);
        }

        // 2) T2.7 低置信缓存：校验通过后、embedding/检索之前（命中不调用 RagRetriever/ChatModel）。
        //    M2 G5 MAJ-06：无 courseId 时用 accessibleCourseIds 归一化 scopeHash 隔离，避免跨可访问范围共享 FAQ 兜底。
        Optional<LowConfidenceCacheEntry> cached = Optional.empty();
        try {
            cached = lowConfidenceCache.get(request.courseId(), accessible, question);
        } catch (RuntimeException e) {
            // 缓存抽象内部已降级；这里兜底防御缓存实现抛出异常（只 warn 不打断答疑）
            log.warn("chat lowconf cache read failed traceId={} queryHash={} error={}",
                    traceId, queryHash, e.getClass().getSimpleName());
        }
        if (cached.isPresent()) {
            LowConfidenceCacheEntry entry = cached.get();
            List<ChatFaqItem> faqs = entry.faqs() == null ? List.of() : entry.faqs();
            long latencyMs = elapsedMillis(startNanos);
            aiChatMetrics.recordFallback(entry.fallbackType());
            log.info("chat lowconf cache hit traceId={} queryHash={} courseId={} fallbackType={} faqCount={} latencyMs={}",
                    traceId, queryHash, request.courseId(), entry.fallbackType(), faqs.size(), latencyMs);
            return new ChatAnswerResponse(
                    entry.answer(),
                    List.of(),
                    entry.confidence(),
                    true,
                    entry.fallbackType(),
                    faqs,
                    null,
                    latencyMs,
                    request.sessionId(),
                    null);
        }

        // 3) 检索（远程 embedding 经熔断器且不在事务内；检索失败按 200 兜底，不向前抛 7003）
        List<RetrievedChunk> chunks;
        try {
            chunks = ragRetriever.retrieve(new RetrievalQuery(retrievalScope, question, topK, efSearch, true));
        } catch (RuntimeException e) {
            log.warn("chat retrieval failed, fallback traceId={} queryHash={} topK={} threshold={} circuitState={} latencyMs={} error={}",
                    traceId, queryHash, topK, threshold,
                    aiResilience.embeddingState().name(), elapsedMillis(startNanos),
                    e.getClass().getSimpleName());
            return fallback(request, accessible, 0.0d, startNanos, traceId, queryHash, topK, threshold,
                    FallbackCause.RETRIEVAL_FAILED, circuitStateOrNull(aiResilience.embeddingState()), e);
        }

        // 4) 越权防御：检索结果 courseId 必须属于 accessibleCourseIds（SQL 已限定，二次校验）
        List<RetrievedChunk> inScope = chunks.stream()
                .filter(chunk -> accessible.contains(chunk.courseId()))
                .toList();
        double top1 = inScope.isEmpty() ? 0.0d : inScope.get(0).similarity();

        // 5) 低置信：不调用模型（AI-03），首次低置信写缓存 + 质量数据
        if (inScope.isEmpty() || top1 < threshold) {
            return fallback(request, accessible, top1, startNanos, traceId, queryHash, topK, threshold,
                    FallbackCause.LOW_SIMILARITY, null, null);
        }

        // 6) prompt + 模型（模型名/温度来自配置；请求可覆写；模型调用经 dashscope-chat 熔断器）
        String model = resolveModel(request.model());
        String answer;
        try {
            ChatResponse response = aiResilience.executeChat(
                    () -> chatModel.call(promptBuilder.build(question, inScope, model)));
            answer = extractAnswer(response);
        } catch (RuntimeException e) {
            // M3 T3.7 质量台 §11.9.2：dashscopeFailureCount = 答疑链路 ChatModel 调用失败次数
            //（异常/超时/熔断短路；空答案与无引用不计入；自启动累计）。
            aiChatMetrics.recordDashscopeFailure();
            log.warn("chat model call failed, fallback traceId={} queryHash={} topK={} threshold={} topSimilarity={} circuitState={} latencyMs={} error={}",
                    traceId, queryHash, topK, threshold, top1,
                    aiResilience.chatState().name(), elapsedMillis(startNanos),
                    e.getClass().getSimpleName());
            return fallback(request, accessible, top1, startNanos, traceId, queryHash, topK, threshold,
                    FallbackCause.MODEL_FAILED, circuitStateOrNull(aiResilience.chatState()), e);
        }
        if (answer == null || answer.isBlank()) {
            log.warn("chat model returned blank answer, fallback traceId={} queryHash={} latencyMs={}",
                    traceId, queryHash, elapsedMillis(startNanos));
            return fallback(request, accessible, top1, startNanos, traceId, queryHash, topK, threshold,
                    FallbackCause.MODEL_BLANK, null, null);
        }

        // 5) 引用强制校验（无有效引用 → 兜底，不返回无引用 answer）
        List<RetrievedChunk> cited = citationParser.selectCitedChunks(inScope, answer);
        if (cited.isEmpty()) {
            log.warn("chat answer without valid citations, fallback traceId={} queryHash={} topSimilarity={} latencyMs={}",
                    traceId, queryHash, top1, elapsedMillis(startNanos));
            return fallback(request, accessible, top1, startNanos, traceId, queryHash, topK, threshold,
                    FallbackCause.NO_CITATION, null, null);
        }

        List<ChatCitation> citations = cited.stream().map(this::toCitation).toList();
        long latencyMs = elapsedMillis(startNanos);
        log.info("chat answered traceId={} queryHash={} topK={} threshold={} topSimilarity={} citationCount={} fallbackType={} model={} latencyMs={}",
                traceId, queryHash, topK, threshold, top1, citations.size(), FallbackType.NONE, model, latencyMs);
        return new ChatAnswerResponse(
                answer.strip(),
                citations,
                Similarity.round2(top1),
                false,
                FallbackType.NONE,
                List.of(),
                model,
                latencyMs,
                request.sessionId(),
                null);
    }

    // ------------------------------------------------------------------
    // fallback
    // ------------------------------------------------------------------

    /**
     * 统一兜底：FAQ（课程级优先→全局，可配 limit）→ 无 FAQ 时通用“未找到可靠内容”文案。
     * 兜底不返回模型原文/引用（AC-M2-02）；FAQ 查询失败也降级为 NONE，保证 200。
     *
     * @param cause         兜底原因（决定是否属低置信质量数据/是否可缓存）
     * @param circuitState  熔断状态（null=非熔断降级；OPEN/HALF_OPEN=熔断降级）
     */
    private ChatAnswerResponse fallback(ChatRequest request, List<Long> accessible, double top1,
                                        long startNanos, String traceId, String queryHash,
                                        int topK, double threshold, FallbackCause cause,
                                        String circuitState, RuntimeException error) {
        List<Long> faqScope = request.courseId() != null ? List.of(request.courseId()) : accessible;
        List<FaqEntry> faqs;
        try {
            faqs = faqFallbackService.findFallbackFaqs(faqScope);
        } catch (RuntimeException e) {
            log.warn("chat fallback faq query failed traceId={} queryHash={} error={}",
                    traceId, queryHash, e.getClass().getSimpleName());
            faqs = List.of();
        }
        FallbackType fallbackType = faqs.isEmpty() ? FallbackType.NONE : FallbackType.FAQ;
        List<ChatFaqItem> items = faqs.stream()
                .map(faq -> new ChatFaqItem(faq.faqId(), faq.question(), faq.answer()))
                .toList();
        long latencyMs = elapsedMillis(startNanos);
        aiChatMetrics.recordFallback(fallbackType);
        log.info("chat fallback traceId={} queryHash={} topK={} threshold={} topSimilarity={} fallbackType={} faqCount={} cause={} circuitState={} latencyMs={} error={}",
                traceId, queryHash, topK, threshold, top1, fallbackType, items.size(), cause, circuitState,
                latencyMs, error == null ? null : error.getClass().getSimpleName());

        if (isLowConfidenceQualitySignal(cause, circuitState)) {
            persistLowConfidence(request, accessible, top1, traceId, queryHash, fallbackType, items);
        }

        return new ChatAnswerResponse(
                FallbackTexts.NOT_FOUND,
                List.of(),
                Similarity.round2(top1),
                true,
                fallbackType,
                items,
                null,
                latencyMs,
                request.sessionId(),
                circuitState);
    }

    /**
     * 低置信首次路径的数据沉淀：质量数据落库 + Redis 缓存（各失败只 warn，不打断答疑）。
     *
     * <p>只对「阈值低置信」与「依赖健康时的检索失败」生效；模型故障/无引用/熔断降级不属于低置信质量数据
     * （避免可用性故障污染质量台，也避免熔断恢复前被缓存挡住）。
     *
     * <p>缓存 key 含可访问课程范围（M2 G5 MAJ-06）：无 courseId 时使用 accessibleCourseIds 归一化 scopeHash，
     * 保证缓存 FAQ 与选择 FAQ 的范围一致。
     */
    private void persistLowConfidence(ChatRequest request, List<Long> accessible, double top1, String traceId,
                                      String queryHash, FallbackType fallbackType,
                                      List<ChatFaqItem> items) {
        // 1) low_confidence_queries 质量数据（JDBC；失败只 warn）
        try {
            lowConfidenceQueryRepository.insert(new LowConfidenceQueryRecord(
                    traceId,
                    request.userId(),
                    request.courseId(),
                    queryHash,
                    QuerySanitizer.preview(request.question()),
                    Similarity.round4(top1),
                    fallbackType));
        } catch (RuntimeException e) {
            log.warn("chat lowconf quality insert failed traceId={} queryHash={} error={}",
                    traceId, queryHash, e.getClass().getSimpleName());
        }
        // 2) 低置信 Redis 缓存（只缓存兜底响应；失败只 warn；key 含课程/可访问范围作用域）
        try {
            lowConfidenceCache.put(request.courseId(), accessible, request.question(),
                    new LowConfidenceCacheEntry(fallbackType, FallbackTexts.NOT_FOUND,
                            Similarity.round2(top1), items));
        } catch (RuntimeException e) {
            log.warn("chat lowconf cache put failed traceId={} queryHash={} error={}",
                    traceId, queryHash, e.getClass().getSimpleName());
        }
    }

    /** 低置信质量信号：阈值低置信恒是；检索失败仅在熔断未打开（依赖可用性问题之外的失败）时记录。 */
    private static boolean isLowConfidenceQualitySignal(FallbackCause cause, String circuitState) {
        if (circuitState != null) {
            return false;
        }
        return cause == FallbackCause.LOW_SIMILARITY || cause == FallbackCause.RETRIEVAL_FAILED;
    }

    private static String circuitStateOrNull(CircuitBreaker.State state) {
        return state == null || state == CircuitBreaker.State.CLOSED ? null : state.name();
    }

    private ChatCitation toCitation(RetrievedChunk chunk) {
        return new ChatCitation(
                chunk.documentId(),
                chunk.chunkId(),
                chunk.courseId(),
                chunk.title(),
                Similarity.round4(chunk.similarity()),
                snippet(chunk.content()));
    }

    private static String snippet(String content) {
        if (content == null) {
            return "";
        }
        return content.length() <= CITATION_SNIPPET_MAX_CHARS
                ? content
                : content.substring(0, CITATION_SNIPPET_MAX_CHARS) + "…";
    }

    // ------------------------------------------------------------------
    // validation / helpers
    // ------------------------------------------------------------------

    private static void validate(ChatRequest request) {
        if (request == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请求体不能为空");
        }
        if (isBlank(request.traceId()) || request.traceId().length() > MAX_ID_LENGTH) {
            throw new BizException(ErrorCode.PARAM_INVALID, "traceId 必填且长度 ≤" + MAX_ID_LENGTH);
        }
        if (request.userId() == null || request.userId() <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "userId 必须为正整数");
        }
        String question = request.question();
        if (question == null || question.isBlank() || question.length() > MAX_QUESTION_LENGTH) {
            throw new BizException(ErrorCode.PARAM_INVALID, "question 长度必须为 1–" + MAX_QUESTION_LENGTH);
        }
        List<Long> accessible = request.accessibleCourseIds();
        if (accessible == null || accessible.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "accessibleCourseIds 不能为空");
        }
        for (Long courseId : accessible) {
            if (courseId == null || courseId <= 0) {
                throw new BizException(ErrorCode.PARAM_INVALID, "accessibleCourseIds 元素必须为正整数");
            }
        }
        if (request.courseId() != null) {
            if (request.courseId() <= 0) {
                throw new BizException(ErrorCode.PARAM_INVALID, "courseId 必须为正整数");
            }
            if (!accessible.contains(request.courseId())) {
                throw new BizException(ErrorCode.PARAM_INVALID, "courseId 必须属于 accessibleCourseIds");
            }
        }
        if (request.model() != null && request.model().length() > MAX_ID_LENGTH) {
            throw new BizException(ErrorCode.PARAM_INVALID, "model 长度必须 ≤" + MAX_ID_LENGTH);
        }
        if (request.sessionId() != null && request.sessionId().length() > MAX_ID_LENGTH) {
            throw new BizException(ErrorCode.PARAM_INVALID, "sessionId 长度必须 ≤" + MAX_ID_LENGTH);
        }
    }

    private String resolveModel(String requestModel) {
        return requestModel != null && !requestModel.isBlank()
                ? requestModel
                : aiProperties.getModel().getChat();
    }

    private static List<Long> distinctCourseIds(List<Long> courseIds) {
        return List.copyOf(new LinkedHashSet<>(courseIds));
    }

    private static String extractAnswer(ChatResponse response) {
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            return null;
        }
        return response.getResult().getOutput().getText();
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** 兜底原因（决定是否写缓存/质量数据，也用于日志定位）。 */
    private enum FallbackCause {
        /** top1 < 阈值 / 检索为空 → 低置信（缓存 + 质量数据）。 */
        LOW_SIMILARITY,
        /** embedding/DB 检索依赖失败，熔断未打开（缓存 + 质量数据）。 */
        RETRIEVAL_FAILED,
        /** 咨询/服务意图（T2.14 N 集）→ 检索/模型前 FAQ 兜底；不写低置信缓存/质量数据。 */
        CONSULTATION,
        /** 模型调用异常（含熔断短路）→ 不缓存/不写质量数据。 */
        MODEL_FAILED,
        /** 模型空答案 → 不缓存/不写质量数据。 */
        MODEL_BLANK,
        /** 答案无有效引用（引用强制）→ 不缓存/不写质量数据。 */
        NO_CITATION
    }
}

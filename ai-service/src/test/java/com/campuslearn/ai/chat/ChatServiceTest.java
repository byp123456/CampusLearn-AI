package com.campuslearn.ai.chat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.campuslearn.ai.chat.api.dto.ChatAnswerResponse;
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
import com.campuslearn.ai.rag.retrieval.RetrievedChunk;
import com.campuslearn.ai.resilience.AiResilience;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.RedisConnectionFailureException;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * T2.7/T2.8 答疑编排单测（不依赖 PG/Redis/外网）：参数校验、阈值边界、成功/兜底分支、
 * 低置信缓存命中/写缓存/故障降级、质量数据落库、熔断降级 circuitState、模型名配置化与日志脱敏。
 *
 * <p>真实 PG + Redis + Fake Embedding/ChatModel 的端到端编排由
 * {@code ChatOrchestrationIntegrationTest}/{@code LowConfidence*IntegrationTest}/
 * {@code ChatResilienceIntegrationTest} 覆盖（禁 mock PG/Redis 核心）。
 */
class ChatServiceTest {

    private static final long COURSE_ID = 20001L;
    private static final List<Long> ACCESSIBLE = List.of(COURSE_ID, 20002L);
    private static final String TRACE_ID = "trace-chat-unit";

    private RagRetriever ragRetriever;
    private ChatModel chatModel;
    private FaqFallbackService faqFallbackService;
    private LowConfidenceCache lowConfidenceCache;
    private LowConfidenceQueryRepository qualityRepository;
    private CircuitBreakerRegistry circuitBreakerRegistry;
    private AiResilience aiResilience;
    private SimpleMeterRegistry meterRegistry;
    private AiChatMetrics aiChatMetrics;
    private AiProperties aiProperties;
    private ChatService chatService;
    private ListAppender<ILoggingEvent> logAppender;
    private Logger chatServiceLogger;

    @BeforeEach
    void setUp() {
        ragRetriever = mock(RagRetriever.class);
        chatModel = mock(ChatModel.class);
        faqFallbackService = mock(FaqFallbackService.class);
        lowConfidenceCache = mock(LowConfidenceCache.class);
        qualityRepository = mock(LowConfidenceQueryRepository.class);
        circuitBreakerRegistry = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .failureRateThreshold(50.0f)
                .slidingWindowSize(10)
                .minimumNumberOfCalls(3)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(2)
                .build());
        aiResilience = new AiResilience(circuitBreakerRegistry);
        meterRegistry = new SimpleMeterRegistry();
        aiChatMetrics = new AiChatMetrics(meterRegistry);
        aiProperties = new AiProperties();
        aiProperties.getRag().setTopK(5);
        aiProperties.getRag().setEfSearch(40);
        aiProperties.getRag().setSimilarityThreshold(0.5d);
        aiProperties.getModel().setChat("qwen-plus");
        // 缓存默认未命中（T2.7）；FAQ 默认空列表（T2.6 语义）；key 含课程/可访问范围作用域（M2 G5 MAJ-06）
        lenient().when(lowConfidenceCache.get(any(), anyList(), any())).thenReturn(Optional.empty());
        lenient().when(faqFallbackService.findFallbackFaqs(anyList())).thenReturn(List.of());
        chatService = new ChatService(ragRetriever, chatModel, new ChatPromptBuilder(aiProperties),
                new ConsultationIntentDetector(), new CitationParser(), faqFallbackService, aiProperties,
                lowConfidenceCache, qualityRepository, aiResilience, aiChatMetrics);

        chatServiceLogger = (Logger) LoggerFactory.getLogger(ChatService.class);
        logAppender = new ListAppender<>();
        logAppender.start();
        chatServiceLogger.addAppender(logAppender);
    }

    @AfterEach
    void tearDown() {
        chatServiceLogger.detachAppender(logAppender);
    }

    @Test
    @DisplayName("参数校验：question/traceId/userId/accessibleCourseIds/courseId 归属非法 → 1001，不触发缓存/检索/模型")
    void invalidParametersRejected() {
        assertParamInvalid(request(null, null));
        assertParamInvalid(request("", null));
        assertParamInvalid(request(" ", null));
        assertParamInvalid(request("a".repeat(1001), null));
        assertParamInvalid(new ChatRequest(TRACE_ID, 10001L, "问题", null, List.of(), null, null));
        assertParamInvalid(new ChatRequest(TRACE_ID, 10001L, "问题", null, null, null, null));
        assertParamInvalid(new ChatRequest("", 10001L, "问题", null, ACCESSIBLE, null, null));
        assertParamInvalid(new ChatRequest(TRACE_ID, null, "问题", null, ACCESSIBLE, null, null));
        // courseId 不在 accessibleCourseIds → 1001
        assertParamInvalid(new ChatRequest(TRACE_ID, 10001L, "问题", 99999L, ACCESSIBLE, null, null));

        verifyNoInteractions(ragRetriever, chatModel, faqFallbackService,
                lowConfidenceCache, qualityRepository);
    }

    @Test
    @DisplayName("正常路径：引用校验通过 → citations/confidence/model/fallback=false/circuitState=null，不写缓存/质量数据")
    void normalPathReturnsCitedAnswer() {
        when(ragRetriever.retrieve(any())).thenReturn(List.of(
                new RetrievedChunk(11L, 90001L, COURSE_ID, "文档", 0, "内容", 0.93d)));
        when(chatModel.call(any(Prompt.class))).thenReturn(chatResponse("答案 [90001#0]"));

        ChatAnswerResponse response = chatService.chat(request("自动配置原理", null));

        assertFalse(response.fallback());
        assertEquals(FallbackType.NONE, response.fallbackType());
        assertEquals(1, response.citations().size());
        assertEquals(90001L, response.citations().get(0).documentId());
        assertEquals(11L, response.citations().get(0).chunkId());
        assertEquals(0, new BigDecimal("0.93").compareTo(response.confidence()));
        assertEquals(2, response.confidence().scale());
        assertEquals("qwen-plus", response.model());
        assertNull(response.circuitState(), "正常路径 circuitState 必须为 null");
        assertTrue(response.latencyMs() >= 0);
        assertTrue(response.faqs().isEmpty());

        verify(lowConfidenceCache, never()).put(any(), anyList(), any(), any());
        verify(qualityRepository, never()).insert(any());
        assertEquals(0.0d, fallbackCount(FallbackType.FAQ));
        assertEquals(1, latencyCount());
    }

    @Test
    @DisplayName("阈值边界：top1 = 0.49 < 0.5 → 不调用模型（兜底）；0.50 不低于阈值 → 正常生成")
    void thresholdBoundaryDecidesGeneration() {
        when(ragRetriever.retrieve(any())).thenReturn(List.of(
                new RetrievedChunk(11L, 90001L, COURSE_ID, "文档", 0, "内容", 0.49d)));
        when(chatModel.call(any(Prompt.class))).thenReturn(chatResponse("答案 [90001#0]"));

        ChatAnswerResponse low = chatService.chat(request("低置信问题", null));
        assertTrue(low.fallback());
        assertEquals(FallbackType.NONE, low.fallbackType());
        assertTrue(low.citations().isEmpty());
        assertTrue(low.answer().contains("未找到可靠内容，建议联系教师"));
        verify(chatModel, never()).call(any(Prompt.class));

        when(ragRetriever.retrieve(any())).thenReturn(List.of(
                new RetrievedChunk(11L, 90001L, COURSE_ID, "文档", 0, "内容", 0.50d)));
        ChatAnswerResponse boundary = chatService.chat(request("边界问题", null));
        assertFalse(boundary.fallback());
        assertEquals(1, boundary.citations().size());
    }

    @Test
    @DisplayName("T2.14 咨询意图：N 集课程咨询类问题 → 检索/模型前直接 FAQ 兜底（citations=[]，不写缓存/质量台）")
    void consultationIntentFallsBackBeforeRetrievalAndModel() {
        ChatAnswerResponse response = chatService.chat(
                request("课程会不会持续更新，购买之后后续更新内容免费看吗？", null));

        assertTrue(response.fallback());
        assertEquals(FallbackType.NONE, response.fallbackType(), "FAQ 库为空 → fallbackType=NONE");
        assertTrue(response.citations().isEmpty(), "咨询兜底禁止返回引用");
        assertEquals(FallbackTexts.NOT_FOUND, response.answer());
        assertEquals(0, new BigDecimal("0.00").compareTo(response.confidence()));
        assertNull(response.model(), "咨询兜底不得回显模型名");
        assertNull(response.circuitState());

        // 必须在检索/模型/低置信缓存之前短路（N 集不得调用模型强答）
        verifyNoInteractions(ragRetriever, chatModel, lowConfidenceCache);
        verify(faqFallbackService).findFallbackFaqs(anyList());
        verify(qualityRepository, never()).insert(any());
        assertEquals(1.0d, fallbackCount(FallbackType.NONE));
    }

    @Test
    @DisplayName("T2.14 咨询意图命中 FAQ：返回 FAQ 兜底（faqs 非空、citations=[]，不调模型/检索）")
    void consultationIntentReturnsFaqWhenAvailable() {
        when(faqFallbackService.findFallbackFaqs(anyList())).thenReturn(List.of(
                new FaqEntry(9L, null, "课程更新策略", "课程按学期更新，具体以课程公告为准")));

        ChatAnswerResponse response = chatService.chat(
                request("我是零基础，可以直接学这门课吗？需要提前准备什么？", null));

        assertTrue(response.fallback());
        assertEquals(FallbackType.FAQ, response.fallbackType());
        assertTrue(response.citations().isEmpty());
        assertEquals(1, response.faqs().size());
        assertEquals(9L, response.faqs().get(0).faqId());
        verifyNoInteractions(ragRetriever, chatModel, lowConfidenceCache);
        verify(qualityRepository, never()).insert(any());
    }


    @Test
    @DisplayName("缓存命中：直接返回缓存兜底响应（不调用 RagRetriever/ChatModel/FAQ 查询），circuitState=null")
    void cacheHitReturnsCachedFallbackWithoutRetrievalAndModel() {
        LowConfidenceCacheEntry entry = new LowConfidenceCacheEntry(
                FallbackType.FAQ,
                FallbackTexts.NOT_FOUND,
                new BigDecimal("0.12"),
                List.of(new ChatFaqItem(7L, "缓存 FAQ", "缓存回答")));
        when(lowConfidenceCache.get(eq(COURSE_ID), anyList(), eq("缓存命中问题"))).thenReturn(Optional.of(entry));

        ChatAnswerResponse response = chatService.chat(request("缓存命中问题", COURSE_ID));

        assertTrue(response.fallback());
        assertEquals(FallbackType.FAQ, response.fallbackType());
        assertEquals(FallbackTexts.NOT_FOUND, response.answer());
        assertEquals(0, new BigDecimal("0.12").compareTo(response.confidence()));
        assertEquals(1, response.faqs().size());
        assertEquals(7L, response.faqs().get(0).faqId());
        assertEquals("缓存回答", response.faqs().get(0).answer());
        assertTrue(response.citations().isEmpty());
        assertNull(response.model());
        assertNull(response.circuitState());
        assertTrue(response.latencyMs() >= 0);

        verifyNoInteractions(ragRetriever, chatModel, faqFallbackService);
        verify(lowConfidenceCache, never()).put(any(), anyList(), any(), any());
        verify(qualityRepository, never()).insert(any());
        assertEquals(1.0d, fallbackCount(FallbackType.FAQ), "缓存命中仍属于兜底响应，需打点");
        assertEquals(1, latencyCount());
    }

    @Test
    @DisplayName("缓存读取故障（Redis 异常）：只降级为未命中，答疑继续正常兜底")
    void cacheLookupFailureDoesNotBreakChat() {
        when(lowConfidenceCache.get(any(), anyList(), any()))
                .thenThrow(new RedisConnectionFailureException("redis down"));
        when(ragRetriever.retrieve(any())).thenReturn(List.of(
                new RetrievedChunk(11L, 90001L, COURSE_ID, "无关文档", 0, "内容", 0.32d)));
        when(faqFallbackService.findFallbackFaqs(anyList())).thenReturn(List.of(
                new FaqEntry(1L, COURSE_ID, "常见问题", "常见回答")));

        ChatAnswerResponse response = assertDoesNotThrow(
                () -> chatService.chat(request("缓存故障问题", COURSE_ID)));

        assertTrue(response.fallback());
        assertEquals(FallbackType.FAQ, response.fallbackType());
        assertEquals(1, response.faqs().size());
    }

    @Test
    @DisplayName("低置信首次：写 Redis 缓存 + 落库质量数据（cacheable fallback）")
    void lowConfidenceWritesCacheAndQualityRecord() {
        String question = "低置信问题";
        when(ragRetriever.retrieve(any())).thenReturn(List.of(
                new RetrievedChunk(11L, 90001L, COURSE_ID, "文档", 0, "内容", 0.32d)));
        when(faqFallbackService.findFallbackFaqs(anyList())).thenReturn(List.of(
                new FaqEntry(3L, COURSE_ID, "低置信 FAQ", "低置信回答")));

        ChatAnswerResponse response = chatService.chat(request(question, COURSE_ID));

        assertTrue(response.fallback());
        assertEquals(FallbackType.FAQ, response.fallbackType());

        ArgumentCaptor<LowConfidenceQueryRecord> recordCaptor =
                ArgumentCaptor.forClass(LowConfidenceQueryRecord.class);
        verify(qualityRepository).insert(recordCaptor.capture());
        LowConfidenceQueryRecord record = recordCaptor.getValue();
        assertEquals(TRACE_ID, record.traceId());
        assertEquals(10001L, record.userId());
        assertEquals(COURSE_ID, record.courseId());
        assertEquals(QuerySanitizer.hash(question), record.queryHash());
        assertEquals(question, record.queryPreview());
        assertEquals(0, new BigDecimal("0.3200").compareTo(record.topSimilarity()));
        assertEquals(FallbackType.FAQ, record.fallbackType());

        ArgumentCaptor<LowConfidenceCacheEntry> entryCaptor =
                ArgumentCaptor.forClass(LowConfidenceCacheEntry.class);
        verify(lowConfidenceCache).put(eq(COURSE_ID), anyList(), eq(question), entryCaptor.capture());
        LowConfidenceCacheEntry entry = entryCaptor.getValue();
        assertEquals(FallbackType.FAQ, entry.fallbackType());
        assertEquals(FallbackTexts.NOT_FOUND, entry.answer());
        assertEquals(0, new BigDecimal("0.32").compareTo(entry.confidence()));
        assertEquals(1, entry.faqs().size());
        assertEquals(3L, entry.faqs().get(0).faqId());

        assertEquals(1.0d, fallbackCount(FallbackType.FAQ));
        assertEquals(1, latencyCount());
    }

    @Test
    @DisplayName("M2 G5 MAJ-06：无 courseId 时低置信缓存读写携带 accessibleCourseIds 范围（由 key 转 scopeHash 隔离）")
    void lowConfidenceCacheUsesAccessibleScopeWhenCourseIdAbsent() {
        when(ragRetriever.retrieve(any())).thenReturn(List.of(
                new RetrievedChunk(11L, 90001L, COURSE_ID, "文档", 0, "内容", 0.32d)));

        chatService.chat(request("低置信范围问题", null));

        verify(lowConfidenceCache).get(eq(null), eq(ACCESSIBLE), eq("低置信范围问题"));
        verify(lowConfidenceCache).put(eq(null), eq(ACCESSIBLE), eq("低置信范围问题"), any());
    }

    @Test
    @DisplayName("质量数据落库失败（PG 异常）：只 warn，不打断兜底（200）")
    void qualityPersistenceFailureDoesNotBreakChat() {
        when(ragRetriever.retrieve(any())).thenReturn(List.of(
                new RetrievedChunk(11L, 90001L, COURSE_ID, "文档", 0, "内容", 0.32d)));
        when(faqFallbackService.findFallbackFaqs(anyList())).thenReturn(List.of(
                new FaqEntry(3L, COURSE_ID, "低置信 FAQ", "低置信回答")));
        doThrow(new DataAccessResourceFailureException("pg down"))
                .when(qualityRepository).insert(any());

        ChatAnswerResponse response = assertDoesNotThrow(
                () -> chatService.chat(request("落库失败问题", COURSE_ID)));

        assertTrue(response.fallback());
        assertEquals(FallbackType.FAQ, response.fallbackType());
        verify(lowConfidenceCache).put(eq(COURSE_ID), anyList(), eq("落库失败问题"), any());
    }

    @Test
    @DisplayName("缓存写入失败（Redis 异常）：只 warn，不打断兜底（200）")
    void cachePutFailureDoesNotBreakChat() {
        when(ragRetriever.retrieve(any())).thenReturn(List.of(
                new RetrievedChunk(11L, 90001L, COURSE_ID, "文档", 0, "内容", 0.32d)));
        when(faqFallbackService.findFallbackFaqs(anyList())).thenReturn(List.of(
                new FaqEntry(3L, COURSE_ID, "低置信 FAQ", "低置信回答")));
        doThrow(new RedisConnectionFailureException("redis down"))
                .when(lowConfidenceCache).put(any(), anyList(), any(), any());

        ChatAnswerResponse response = assertDoesNotThrow(
                () -> chatService.chat(request("缓存写失败问题", COURSE_ID)));

        assertTrue(response.fallback());
        assertEquals(FallbackType.FAQ, response.fallbackType());
    }

    @Test
    @DisplayName("检索依赖失败 → 200 兜底（FAQ/NONE），不向前抛 7003；依赖健康时按低置信落库/缓存")
    void retrievalFailureFallsBackWithoutModel() {
        when(ragRetriever.retrieve(any()))
                .thenThrow(new BizException(ErrorCode.AI_DEPENDENCY_TIMEOUT, "检索超时"));
        when(faqFallbackService.findFallbackFaqs(anyList())).thenReturn(List.of(
                new FaqEntry(1L, COURSE_ID, "常见问题", "常见回答")));

        ChatAnswerResponse response = assertDoesNotThrow(() -> chatService.chat(request("问题", null)));

        assertTrue(response.fallback());
        assertEquals(FallbackType.FAQ, response.fallbackType());
        assertEquals(1, response.faqs().size());
        verify(chatModel, never()).call(any(Prompt.class));
        ArgumentCaptor<LowConfidenceQueryRecord> recordCaptor =
                ArgumentCaptor.forClass(LowConfidenceQueryRecord.class);
        verify(qualityRepository).insert(recordCaptor.capture());
        assertEquals(0, new BigDecimal("0.0000").compareTo(recordCaptor.getValue().topSimilarity()));
        verify(lowConfidenceCache).put(eq(null), anyList(), eq("问题"), any());
    }

    @Test
    @DisplayName("模型异常/空答案 → 200 兜底，不抛裸异常；非低置信故障不写缓存/质量数据")
    void modelFailureFallsBack() {
        when(ragRetriever.retrieve(any())).thenReturn(List.of(
                new RetrievedChunk(11L, 90001L, COURSE_ID, "文档", 0, "内容", 0.95d)));
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("dashscope timeout"));

        ChatAnswerResponse exceptionFallback = assertDoesNotThrow(() -> chatService.chat(request("问题", null)));
        assertTrue(exceptionFallback.fallback());
        assertEquals(FallbackType.NONE, exceptionFallback.fallbackType());
        assertNull(exceptionFallback.circuitState(), "普通模型故障（熔断未开）不带 circuitState");
        verify(lowConfidenceCache, never()).put(any(), anyList(), any(), any());
        verify(qualityRepository, never()).insert(any());

        when(chatModel.call(any(Prompt.class))).thenReturn(chatResponse(""));
        ChatAnswerResponse blankFallback = assertDoesNotThrow(() -> chatService.chat(request("空答案", null)));
        assertTrue(blankFallback.fallback());
        assertTrue(blankFallback.citations().isEmpty());
    }

    @Test
    @DisplayName("答案无合法引用 → 兜底，不返回模型原文（引用强制，Spec §8.2）")
    void answerWithoutCitationsFallsBack() {
        when(ragRetriever.retrieve(any())).thenReturn(List.of(
                new RetrievedChunk(11L, 90001L, COURSE_ID, "文档", 0, "内容", 0.95d)));
        when(chatModel.call(any(Prompt.class))).thenReturn(chatResponse("这段答案没有任何引用。"));

        ChatAnswerResponse response = chatService.chat(request("问题", null));

        assertTrue(response.fallback());
        assertTrue(response.citations().isEmpty());
        assertNotEquals("这段答案没有任何引用。", response.answer(), "不得返回无引用 answer");
        assertTrue(response.answer().contains("未找到可靠内容"));
        verify(lowConfidenceCache, never()).put(any(), anyList(), any(), any());
        verify(qualityRepository, never()).insert(any());
    }

    @Test
    @DisplayName("熔断 OPEN → 模型短路，200 兜底且 circuitState=OPEN（契约 §6.1 熔断降级）")
    void circuitOpenModelFallbackCarriesOpenState() {
        when(ragRetriever.retrieve(any())).thenReturn(List.of(
                new RetrievedChunk(11L, 90001L, COURSE_ID, "文档", 0, "内容", 0.95d)));
        circuitBreakerRegistry.circuitBreaker(AiResilience.CHAT_CIRCUIT_BREAKER).transitionToOpenState();

        ChatAnswerResponse response = assertDoesNotThrow(() -> chatService.chat(request("熔断问题", null)));

        assertTrue(response.fallback());
        assertEquals(FallbackType.NONE, response.fallbackType());
        assertEquals("OPEN", response.circuitState(), "熔断降级必须填 circuitState=OPEN");
        verify(chatModel, never()).call(any(Prompt.class));
        verify(lowConfidenceCache, never()).put(any(), anyList(), any(), any());
        verify(qualityRepository, never()).insert(any());
    }

    @Test
    @DisplayName("embedding 熔断 OPEN → 检索短路兜底且 circuitState=OPEN；非低置信故障不写缓存/质量数据")
    void embeddingCircuitOpenCarriesOpenState() {
        circuitBreakerRegistry.circuitBreaker(AiResilience.EMBEDDING_CIRCUIT_BREAKER).transitionToOpenState();
        when(ragRetriever.retrieve(any()))
                .thenThrow(new BizException(ErrorCode.AI_DEPENDENCY_TIMEOUT, "依赖超时"));

        ChatAnswerResponse response = assertDoesNotThrow(() -> chatService.chat(request("embedding熔断", null)));

        assertTrue(response.fallback());
        assertEquals("OPEN", response.circuitState());
        verify(lowConfidenceCache, never()).put(any(), anyList(), any(), any());
        verify(qualityRepository, never()).insert(any());
    }

    @Test
    @DisplayName("request.model 覆写配置模型（模型名可配 + 请求级覆写）")
    void requestModelOverridesConfiguredModel() {
        when(ragRetriever.retrieve(any())).thenReturn(List.of(
                new RetrievedChunk(11L, 90001L, COURSE_ID, "文档", 0, "内容", 0.95d)));
        when(chatModel.call(any(Prompt.class))).thenReturn(chatResponse("答案 [90001#0]"));

        ChatAnswerResponse response = chatService.chat(new ChatRequest(
                TRACE_ID, 10001L, "问题", null, ACCESSIBLE, "qwen-max-override", "session-x"));

        ArgumentCaptor<Prompt> promptCaptor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(promptCaptor.capture());
        assertEquals("qwen-max-override", promptCaptor.getValue().getOptions().getModel());
        assertEquals("qwen-max-override", response.model());
        assertEquals("session-x", response.sessionId());
    }

    @Test
    @DisplayName("日志含 traceId/queryHash/topK/阈值/fallbackType/latencyMs，不打印完整 question 明文")
    void logsDoNotLeakQuestionPlaintext() {
        String secretQuestion = "PLAINTEXT_MARKER_非常敏感的完整用户问题_" + "补充".repeat(120);
        when(ragRetriever.retrieve(any())).thenThrow(new BizException(ErrorCode.AI_DEPENDENCY_TIMEOUT, "检索超时"));

        chatService.chat(new ChatRequest(TRACE_ID + "-log", 10001L, secretQuestion, null, ACCESSIBLE, null, null));

        String logs = logAppender.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .collect(Collectors.joining("\n"));
        assertFalse(logs.contains("PLAINTEXT_MARKER"), "日志不得打印 question 明文: " + logs);
        assertFalse(logs.contains(secretQuestion), "日志不得打印完整 question: " + logs);
        assertTrue(logs.contains("queryHash="), "日志应包含 question 哈希: " + logs);
        assertTrue(logs.contains("traceId="), "日志应包含 traceId: " + logs);
        assertTrue(logs.contains("topK="), "日志应包含 topK: " + logs);
        assertTrue(logs.contains("threshold="), "日志应包含相似度阈值: " + logs);
        assertTrue(logs.contains("fallbackType="), "日志应包含 fallbackType: " + logs);
        assertTrue(logs.contains("latencyMs="), "日志应包含 latencyMs: " + logs);
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private ChatRequest request(String question, Long courseId) {
        return new ChatRequest(TRACE_ID, 10001L, question, courseId, ACCESSIBLE, null, null);
    }

    private ChatResponse chatResponse(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private void assertParamInvalid(ChatRequest request) {
        BizException exception = assertThrows(BizException.class, () -> chatService.chat(request));
        assertEquals(ErrorCode.PARAM_INVALID.code(), exception.errorCode().code());
    }

    private double fallbackCount(FallbackType type) {
        Counter counter = meterRegistry.find(AiChatMetrics.FALLBACK_COUNTER)
                .tag(AiChatMetrics.FALLBACK_TYPE_TAG, type.name()).counter();
        return counter == null ? 0.0d : counter.count();
    }

    private long latencyCount() {
        Timer timer = meterRegistry.find(AiChatMetrics.LATENCY_TIMER).timer();
        return timer == null ? 0L : timer.count();
    }
}

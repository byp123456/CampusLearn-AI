package com.campuslearn.ai.recommend;

import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.recommend.api.dto.RecommendRerankRequest;
import com.campuslearn.ai.recommend.api.dto.RecommendRerankResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * ai-service 推荐重排编排（M3 T3.6 / {@code Implements.md} v1.5 §11.2 / REC-03）。
 *
 * <pre>
 * 1. 参数校验：traceId/userId/candidates 由 Bean Validation；scene 枚举校验（非法 → 1001）
 * 2. prompt：只含候选 courseId/title/score/ruleReason；system 禁止新增/编造课程，只输出 JSON
 * 3. ChatModel（经独立熔断器 dashscope-rerank；模型名/温度配置注入，禁止硬编码；不重试）
 * 4. 解析 + 合法性校验：ranking ⊆ 候选、无重复、非空；失败 → 200 兜底（原顺序 + 无解释 + fallback=true）
 * 5. 任何异常/熔断/空输出 → 200 兜底，不抛 5xx（业务不因 AI 失败而失败）
 * </pre>
 *
 * <p>日志：traceId/scene/candidateCount/rankingSize/fallback/latencyMs/circuitState/error 类名；
 * <b>不打印模型原文</b>（可能含用户/课程信息），只记录长度与解析结果摘要。
 */
@Slf4j
@Service
public class RecommendRerankService {

    private static final Set<String> ALLOWED_SCENES = Set.of("HOME", "COURSE_DETAIL", "LEARNING");

    private final ChatModel chatModel;
    private final RecommendPromptBuilder promptBuilder;
    private final RecommendRerankParser parser;
    private final RecommendResilience resilience;
    private final RecommendProperties properties;

    public RecommendRerankService(ChatModel chatModel,
                                  RecommendPromptBuilder promptBuilder,
                                  RecommendRerankParser parser,
                                  RecommendResilience resilience,
                                  RecommendProperties properties) {
        this.chatModel = chatModel;
        this.promptBuilder = promptBuilder;
        this.parser = parser;
        this.resilience = resilience;
        this.properties = properties;
    }

    /**
     * 执行推荐重排（Top-5 + 一句解释）。
     *
     * @param request 已通过 Bean Validation 的内部请求
     * @return 正常：ranking + explanation + fallback=false；失败：原候选顺序 + fallback=true（HTTP 200）
     * @throws BizException {@code 1001} scene 非法/候选超出上限（请求级校验失败，不是降级场景）
     */
    public RecommendRerankResponse rerank(RecommendRerankRequest request) {
        validate(request);
        long startNanos = System.nanoTime();
        List<Long> candidateIds = request.candidates().stream()
                .map(RecommendRerankRequest.Candidate::courseId)
                .toList();
        try {
            ChatResponse response = resilience.executeRerank(
                    () -> chatModel.call(promptBuilder.build(request.scene(), request.candidates())));
            String text = extractAnswer(response);
            if (text == null || text.isBlank()) {
                return fallback(request, candidateIds, startNanos, "blank_model_output");
            }
            Optional<RecommendRerankParser.Parsed> parsed = parser.parse(text, candidateIds, properties.getTopN());
            if (parsed.isEmpty()) {
                return fallback(request, candidateIds, startNanos, "invalid_model_output");
            }
            RecommendRerankParser.Parsed result = parsed.get();
            String explanation = normalizeExplanation(result.explanation());
            log.info("recommend rerank completed traceId={} scene={} candidateCount={} rankingSize={} "
                            + "explainAvailable={} latencyMs={} circuitState={}",
                    request.traceId(), request.scene(), candidateIds.size(), result.ranking().size(),
                    explanation != null, elapsedMillis(startNanos), resilience.stateName());
            return new RecommendRerankResponse(result.ranking(), explanation, false);
        } catch (RuntimeException e) {
            // 模型异常/超时/熔断（CallNotPermittedException）：200 兜底，不向业务抛 5xx
            log.warn("recommend rerank degraded traceId={} scene={} candidateCount={} latencyMs={} "
                            + "circuitState={} error={}",
                    request.traceId(), request.scene(), candidateIds.size(), elapsedMillis(startNanos),
                    resilience.stateName(), e.getClass().getSimpleName());
            return new RecommendRerankResponse(candidateIds, null, true);
        }
    }

    // ------------------------------------------------------------------ 校验/兜底

    private static void validate(RecommendRerankRequest request) {
        if (request == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请求体不能为空");
        }
        String scene = request.scene() == null ? "" : request.scene().trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_SCENES.contains(scene)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "scene 仅支持 HOME/COURSE_DETAIL/LEARNING");
        }
    }

    private RecommendRerankResponse fallback(RecommendRerankRequest request, List<Long> candidateIds,
                                             long startNanos, String reason) {
        log.warn("recommend rerank fallback traceId={} scene={} candidateCount={} reason={} latencyMs={} circuitState={}",
                request.traceId(), request.scene(), candidateIds.size(), reason, elapsedMillis(startNanos),
                resilience.stateName());
        return new RecommendRerankResponse(candidateIds, null, true);
    }

    private String normalizeExplanation(String explanation) {
        if (explanation == null || explanation.isBlank()) {
            return null;
        }
        String trimmed = explanation.trim();
        int maxChars = properties.getExplanationMaxChars();
        return trimmed.length() <= maxChars ? trimmed : trimmed.substring(0, maxChars);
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
}

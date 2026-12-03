package com.campuslearn.ai.vo;

import com.campuslearn.common.enums.FallbackType;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.util.List;

/**
 * 公网答疑响应 {@code data}（{@code Implements.md} v1.4 §6.1；M2 T2.9）。
 *
 * <p>字段与契约冻结结构一致：
 * <ul>
 *   <li>正常/低置信兜底：{@code answer/citations/confidence/fallback/fallbackType/faqs/circuitState/model/latencyMs/sessionId}；</li>
 *   <li>业务侧降级（ai-service 不可达/超时/7002/7003/熔断）：{@code fallback=true, fallbackType=AI_BUSY}，
 *       额外附 {@code hotCourses[]}（热门上架课程 ≤5 条）与业务侧 {@code circuitState}；</li>
 *   <li>{@code faqs} 始终为数组（无 FAQ 为空数组）；{@code circuitState} 可空；{@code hotCourses}
 *       仅在业务侧降级时出现（其它场景不序列化，避免扩大 §6.1 已冻结字段集）。</li>
 * </ul>
 *
 * <p>traceId 位于统一响应包裹外层（{@link com.campuslearn.common.api.ApiResponse}），不在 data 内。
 *
 * @param answer      答案文本（降级时为配置化提示文案）
 * @param citations   引用来源（兜底恒为空列表）
 * @param confidence  置信度（0–1；降级为 0）
 * @param fallback    是否兜底
 * @param fallbackType 兜底类型
 * @param faqs        低置信 FAQ（仅 fallbackType=FAQ 时非空；无则空数组）
 * @param hotCourses  热门课程（仅业务侧 AI_BUSY 降级时非空）
 * @param circuitState 业务侧/ai-service 熔断状态（可空）
 * @param model       实际使用的模型名（兜底未调用模型时为 null）
 * @param latencyMs   服务端计时（毫秒）
 * @param sessionId   会话 ID 回显（P1 预留）
 */
public record AiChatResponseVO(
        String answer,
        List<CitationVO> citations,
        BigDecimal confidence,
        boolean fallback,
        FallbackType fallbackType,
        List<FaqVO> faqs,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<HotCourseVO> hotCourses,
        String circuitState,
        String model,
        long latencyMs,
        String sessionId) {

    /**
     * 引用来源（§6.1 citations[]）。
     *
     * @param documentId 业务侧文档 ID
     * @param chunkId    chunk ID
     * @param courseId   课程 ID
     * @param title      文档标题
     * @param similarity 余弦相似度（0–1，保留 4 位小数）
     * @param snippet    原文摘要（≤200 字符）
     */
    public record CitationVO(
            long documentId,
            long chunkId,
            long courseId,
            String title,
            BigDecimal similarity,
            String snippet) {
    }

    /**
     * 低置信 FAQ 条目（§6.1 faqs[]）。
     */
    public record FaqVO(long faqId, String question, String answer) {
    }

    /**
     * 热门课程降级项（AI_BUSY 时附带的推荐入口，字段 courseId/title/coverUrl）。
     */
    public record HotCourseVO(long courseId, String title, String coverUrl) {
    }
}

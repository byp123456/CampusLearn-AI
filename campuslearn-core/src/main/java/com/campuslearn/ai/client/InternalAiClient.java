package com.campuslearn.ai.client;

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

/**
 * 业务单体 → ai-service 内部接口客户端（{@code Implements.md} §11，前缀 {@code /internal/v1}）。
 *
 * <p>实现约定（{@code InternalAiClientImpl}）：
 * <ul>
 *   <li>每次请求自动按 §2 内部签名（四个 {@code X-Internal-*} 头），并把 traceId 写入
 *       {@code X-Trace-Id} 头与 POST body 的 {@code traceId} 字段；</li>
 *   <li>connect/read 超时固定可配（默认 2s/5s），禁止无限等待；</li>
 *   <li><b>禁止在数据库事务内调用</b>（AGENTS §5.1 / RED-07）：本接口不开事务，调用方必须在
 *       事务提交后调用（写接口经 {@code AfterCommitRunner}），避免远程调用拉长事务；</li>
 *   <li>失败语义：非 2xx → {@link com.campuslearn.ai.exception.AiServiceException}；
 *       网络异常/超时/密钥缺失 → {@link com.campuslearn.ai.exception.AiServiceUnavailableException}，
 *       上层（T2.9 答疑编排）捕获后降级为 AI_BUSY/热门课程，不向前端暴露内部错误码。</li>
 * </ul>
 *
 * <p>本接口不启动 ai-service、不做重试；重试策略由调用方按契约 §11 通用约定决定
 * （仅幂等 GET 与可重试 5xx/7003，1001/2010/2011/2012 禁止重试）。
 */
public interface InternalAiClient {

    /** 组件健康 {@code GET /internal/v1/health}（§11.3）。 */
    AiHealth health();

    /**
     * 内部答疑 {@code POST /internal/v1/chat}（§11.1，M2 T2.9 使用）。
     *
     * <p>同步只读；返回 {@code answer/citations/confidence/fallback/fallbackType/faqs/...}。
     * 低置信/模型故障由 ai-service 返回 HTTP 200 + 兜底结构；本方法只对传输/契约层失败抛异常，
     * 由 {@link com.campuslearn.ai.service.AiChatServiceImpl} 在熔断包装下降级为 AI_BUSY。
     */
    AiChatResult chat(AiChatCommand command);

    /** 文档入库（异步）{@code POST /internal/v1/rag/ingest}（§11.4），T2.11 使用。 */
    RagIngestResult ragIngest(RagIngestCommand command);

    /** 入库任务状态 {@code GET /internal/v1/rag/ingest/{taskId}}（§11.5），T2.11 使用。 */
    RagIngestTask ragIngestStatus(String taskId);

    /** 检索 {@code POST /internal/v1/rag/search}（§11.6），T2.5/T2.11 使用。 */
    RagSearchResult ragSearch(RagSearchCommand command);

    /**
     * 内部推荐重排 {@code POST /internal/v1/recommend/rerank}（§11.2，M3 T3.6 使用）。
     *
     * <p>同步只读；只对候选做 Top-5 重排 + 一句解释。ai-service 失败/超时/非法输出时返回 200 +
     * {@code fallback=true}（原顺序、无解释）；本方法只对传输/契约层失败抛异常，
     * 由推荐编排（{@code RecommendReranker}）在 600ms 预算 + 独立熔断包装下降级为规则结果。
     */
    RecommendRerankResult recommendRerank(RecommendRerankCommand command);

    /** 文档删除 {@code DELETE /internal/v1/rag/documents/{documentId}}（§11.7.1），T2.11 使用。 */
    RagDocumentDeleteResult deleteRagDocument(long documentId);

    /** 课程上下架同步 {@code POST /internal/v1/rag/course-status}（§11.7.2），T2.11 使用。 */
    CourseStatusResult ragCourseStatus(long courseId, boolean onShelf);

    /** 低置信兜底 FAQ 查询 {@code GET /internal/v1/faq}（§11.8.1），T2.7 使用；courseId 可空=全局。 */
    FaqListResult listFaq(Long courseId);

    /**
     * FAQ 运营分页查询 {@code GET /internal/v1/faq?page=&pageSize=}（§11.8.1 运营模式），T2.12 使用。
     *
     * @param courseId 课程过滤（可空）
     * @param enabled  启用状态过滤（可空=全部）
     */
    FaqPageResult listFaqPage(Long courseId, Boolean enabled, int page, int pageSize);

    /** 新增 FAQ {@code POST /internal/v1/faq}（§11.8.2），T2.12 使用。 */
    FaqCreatedResult createFaq(FaqCreateCommand command);

    /** 更新 FAQ {@code PUT /internal/v1/faq/{faqId}}（§11.8.3），T2.12 使用。 */
    FaqUpdatedResult updateFaq(long faqId, FaqUpdateCommand command);

    /** 删除 FAQ {@code DELETE /internal/v1/faq/{faqId}}（§11.8.4），T2.12 使用；不存在返回内部 3001。 */
    FaqDeletedResult deleteFaq(long faqId);

    /**
     * 低置信 query 列表 {@code GET /internal/v1/quality/low-confidence}（§11.9.1，M3 T3.7 使用）。
     *
     * <p>同步只读；AI 质量台公网 §9.1 经业务侧鉴权后转发。排序 {@code id DESC}、分页字段与
     * records[] 对齐 §11.9.1；参数非法时 ai-service 返回内部 1001/1002，由上层映射为公网错误。
     */
    LowConfidenceQueryPageResult lowConfidenceQueries(LowConfidenceQueryCommand command);

    /**
     * 降级/熔断指标 {@code GET /internal/v1/quality/metrics}（§11.9.2，M3 T3.7 使用）。
     *
     * <p>同步只读；字段与公网 §9.2 同名同义，{@code note} 为 P0 诚实口径说明（只加不删）。
     */
    QualityMetricsResult qualityMetrics(QualityMetricsCommand command);
}

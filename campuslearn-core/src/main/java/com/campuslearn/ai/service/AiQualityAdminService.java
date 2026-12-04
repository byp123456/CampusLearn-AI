package com.campuslearn.ai.service;

import com.campuslearn.ai.vo.LowConfidenceQueryVO;
import com.campuslearn.ai.vo.QualityMetricsVO;
import com.campuslearn.common.api.PageResult;

/**
 * AI 质量台应用服务（M3 T3.7/T3.8，{@code Implements.md} v1.5.1 §9.1/§9.2）：
 * 鉴权后把公网质量台查询转发到 ai-service 内部接口（§11.9），内部错误码经
 * {@link AiForwardErrors} 脱敏映射，不向公网暴露内部细节。
 *
 * <p>「加入 FAQ」不新增接口：前端以 M2 公网 {@code POST /api/v1/admin/ai/faq}（§9.3）组合完成
 * （预填低置信记录 {@code queryPreview} 作为 question）。
 */
public interface AiQualityAdminService {

    /**
     * 低置信 query 分页列表（§9.1）。
     *
     * @param from         创建时间下界（ISO-8601 带偏移，可空）
     * @param to           创建时间上界（ISO-8601 带偏移，可空）
     * @param courseId     课程过滤（可空）
     * @param fallbackType 兜底类型过滤（§6.1 枚举名，可空）
     * @param page         页码（≥1）
     * @param pageSize     每页条数（1–100）
     * @return 分页结果（records 字段对齐 §11.9.1）
     */
    PageResult<LowConfidenceQueryVO> listLowConfidence(String from, String to, Long courseId,
                                                       String fallbackType, int page, int pageSize);

    /**
     * 降级/熔断统计（§9.2；字段与内部 §11.9.2 同名同义）。
     *
     * @param from        ISO-8601 带偏移起始时间（必填）
     * @param to          ISO-8601 带偏移结束时间（必填）
     * @param granularity hour/day（缺省 day；P0 仅契约兼容）
     */
    QualityMetricsVO metrics(String from, String to, String granularity);
}

package com.campuslearn.ai.service;

import com.campuslearn.ai.dto.FaqCreateRequest;
import com.campuslearn.ai.dto.FaqUpdateRequest;
import com.campuslearn.ai.vo.FaqCreatedVO;
import com.campuslearn.ai.vo.FaqDeletedVO;
import com.campuslearn.ai.vo.FaqUpdatedVO;
import com.campuslearn.ai.vo.FaqVO;
import com.campuslearn.common.api.PageResult;

/**
 * FAQ 运营应用服务（{@code Implements.md} v1.4 §9.3/§9.4，M2 T2.12）：
 * 业务侧鉴权/课程校验 → 转发 ai-service 内部 FAQ 接口（§11.8）。
 */
public interface FaqAdminService {

    /** 新增 FAQ（公网 201，data.faqId）。 */
    FaqCreatedVO create(FaqCreateRequest request);

    /** 分页查询 FAQ（可按 courseId 过滤）。 */
    PageResult<FaqVO> list(Long courseId, int page, int pageSize);

    /** 更新 FAQ（全量覆盖；不存在 → 404/3001）。 */
    FaqUpdatedVO update(long faqId, FaqUpdateRequest request);

    /** 删除 FAQ（不存在 → 404/3001）。 */
    FaqDeletedVO delete(long faqId);
}

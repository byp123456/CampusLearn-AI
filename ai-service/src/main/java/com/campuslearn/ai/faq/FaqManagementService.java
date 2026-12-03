package com.campuslearn.ai.faq;

import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.common.time.IsoTimes;
import com.campuslearn.ai.faq.api.dto.FaqCreateRequest;
import com.campuslearn.ai.faq.api.dto.FaqCreatedResponse;
import com.campuslearn.ai.faq.api.dto.FaqDeletedResponse;
import com.campuslearn.ai.faq.api.dto.FaqItemResponse;
import com.campuslearn.ai.faq.api.dto.FaqListResponse;
import com.campuslearn.ai.faq.api.dto.FaqUpdateRequest;
import com.campuslearn.ai.faq.api.dto.FaqUpdatedResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * FAQ 运营维护 + 兜底查询应用服务（{@code Implements.md} v1.4 §11.8）。
 *
 * <p>查询两模式（契约 §11.8.1）：
 * <ul>
 *   <li><b>兜底模式</b>（不传 {@code page}）：仅 {@code enabled=true}；传 {@code courseId} 时
 *       课程级优先、不足 {@code limit} 条回退全局；缺省 {@code courseId} 只返回全局；按 id ASC；</li>
 *   <li><b>运营模式</b>（传 {@code page}）：按 courseId/enabled 过滤（可含禁用项/跨课程），
 *       不回退全局；id DESC 稳定分页，返回分页字段。</li>
 * </ul>
 *
 * <p>写操作成功即时生效（低置信兜底读取同一 {@code faq_entries} 表，M2 Spec §8.3）；
 * 变更无需重启。
 */
@Slf4j
@Service
public class FaqManagementService {

    /** 契约 §11.8.1：兜底 limit 1–10，默认 5。 */
    public static final int MIN_LIMIT = 1;
    public static final int MAX_LIMIT = 10;
    public static final int DEFAULT_LIMIT = 5;
    /** 契约 §11.8.1：运营分页 pageSize 1–100，默认 10。 */
    public static final int MIN_PAGE_SIZE = 1;
    public static final int MAX_PAGE_SIZE = 100;
    public static final int DEFAULT_PAGE_SIZE = 10;
    /** 契约 §1.5：page*pageSize ≤ 10000。 */
    private static final long MAX_OFFSET = 10_000L;
    /** 契约 §11.8.2/§11.8.3：question 1–500、answer 1–2000。 */
    private static final int MAX_QUESTION_LENGTH = 500;
    private static final int MAX_ANSWER_LENGTH = 2000;

    private final FaqRepository repository;

    public FaqManagementService(FaqRepository repository) {
        this.repository = repository;
    }

    /**
     * FAQ 查询（兜底模式 / 运营分页模式，由 {@code page} 是否存在区分）。
     *
     * @throws BizException {@code 1001} courseId/limit/pageSize 非法；{@code 1002} 分页非法/深翻页
     */
    @Transactional(readOnly = true)
    public FaqListResponse list(Long courseId, Boolean enabled, Integer page, Integer pageSize,
                                Integer limit) {
        if (courseId != null && courseId <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "courseId 必须为正整数");
        }
        if (page != null) {
            return listManagementMode(courseId, enabled, page, pageSize);
        }
        return listFallbackMode(courseId, limit);
    }

    private FaqListResponse listFallbackMode(Long courseId, Integer limit) {
        int effectiveLimit = limit == null ? DEFAULT_LIMIT : limit;
        if (effectiveLimit < MIN_LIMIT || effectiveLimit > MAX_LIMIT) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "limit 必须在 " + MIN_LIMIT + "–" + MAX_LIMIT + " 之间");
        }
        List<FaqRecord> records = new ArrayList<>(effectiveLimit);
        if (courseId != null) {
            records.addAll(repository.findEnabledCourseLevel(courseId, effectiveLimit));
        }
        int remaining = effectiveLimit - records.size();
        if (remaining > 0) {
            records.addAll(repository.findEnabledGlobal(remaining));
        }
        return FaqListResponse.fallback(records.stream().map(FaqManagementService::toItem).toList());
    }

    private FaqListResponse listManagementMode(Long courseId, Boolean enabled, int page, Integer pageSize) {
        int effectivePage = page;
        int effectivePageSize = pageSize == null ? DEFAULT_PAGE_SIZE : pageSize;
        if (effectivePage < 1) {
            throw new BizException(ErrorCode.PARAM_INVALID, "page 必须 ≥1");
        }
        if (effectivePageSize < MIN_PAGE_SIZE || effectivePageSize > MAX_PAGE_SIZE) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "pageSize 必须在 " + MIN_PAGE_SIZE + "–" + MAX_PAGE_SIZE + " 之间");
        }
        if ((long) effectivePage * effectivePageSize > MAX_OFFSET) {
            throw new BizException(ErrorCode.PAGINATION_INVALID,
                    "深翻页超出上限，请缩小范围或增加筛选条件");
        }
        long total = repository.count(courseId, enabled);
        int offset = (effectivePage - 1) * effectivePageSize;
        List<FaqItemResponse> faqs = repository.findPage(courseId, enabled, effectivePageSize, offset)
                .stream().map(FaqManagementService::toItem).toList();
        long totalPages = total == 0 ? 0 : (total + effectivePageSize - 1) / effectivePageSize;
        return FaqListResponse.paged(faqs, effectivePage, effectivePageSize, total, totalPages);
    }

    /**
     * 新增 FAQ（非严格幂等：相同问答允许新增多份，契约 §11.8.2）。
     *
     * @throws BizException {@code 1001} 参数非法
     */
    @Transactional
    public FaqCreatedResponse create(FaqCreateRequest request) {
        if (request == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请求体不能为空");
        }
        String question = requireText(request.question(), "question", MAX_QUESTION_LENGTH);
        String answer = requireText(request.answer(), "answer", MAX_ANSWER_LENGTH);
        Long courseId = requireCourseId(request.courseId());
        requireTraceId(request.traceId());
        boolean enabled = request.enabled() == null || request.enabled();
        FaqRecord record = repository.insert(courseId, question, answer, enabled);
        log.info("faq created faqId={} courseId={} enabled={} traceId={}",
                record.faqId(), record.courseId(), record.enabled(), request.traceId());
        return new FaqCreatedResponse(record.faqId(), record.enabled(), IsoTimes.toIso(record.updatedAt()));
    }

    /**
     * 全量覆盖更新 FAQ（同值重复更新幂等）。
     *
     * @throws BizException {@code 1001} 参数非法；{@code 3001} faqId 不存在
     */
    @Transactional
    public FaqUpdatedResponse update(long faqId, FaqUpdateRequest request) {
        if (faqId <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "faqId 必须为正整数");
        }
        if (request == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请求体不能为空");
        }
        String question = requireText(request.question(), "question", MAX_QUESTION_LENGTH);
        String answer = requireText(request.answer(), "answer", MAX_ANSWER_LENGTH);
        Long courseId = requireCourseId(request.courseId());
        requireTraceId(request.traceId());
        if (request.enabled() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "enabled 必填");
        }
        FaqRecord record = repository.update(faqId, courseId, question, answer, request.enabled())
                .orElseThrow(() -> new BizException(ErrorCode.RESOURCE_NOT_FOUND, "FAQ 不存在"));
        log.info("faq updated faqId={} courseId={} enabled={} traceId={}",
                faqId, courseId, request.enabled(), request.traceId());
        return new FaqUpdatedResponse(record.faqId(), IsoTimes.toIso(record.updatedAt()));
    }

    /**
     * 物理删除 FAQ（不存在 → 3001；状态幂等，无额外副作用）。
     *
     * @throws BizException {@code 1001} faqId 非法；{@code 3001} faqId 不存在
     */
    @Transactional
    public FaqDeletedResponse delete(long faqId) {
        if (faqId <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "faqId 必须为正整数");
        }
        int deleted = repository.delete(faqId);
        if (deleted == 0) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "FAQ 不存在");
        }
        log.info("faq deleted faqId={}", faqId);
        return new FaqDeletedResponse(faqId, true);
    }

    // ------------------------------------------------------------------ helpers

    private static FaqItemResponse toItem(FaqRecord record) {
        return new FaqItemResponse(record.faqId(), record.question(), record.answer(),
                record.courseId(), record.enabled(),
                IsoTimes.toIso(record.createdAt()), IsoTimes.toIso(record.updatedAt()));
    }

    private static String requireText(String value, String field, int maxLength) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, field + " 不能为空");
        }
        if (trimmed.length() > maxLength) {
            throw new BizException(ErrorCode.PARAM_INVALID, field + " 长度不能超过 " + maxLength);
        }
        return trimmed;
    }

    private static Long requireCourseId(Long courseId) {
        if (courseId != null && courseId <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "courseId 必须为正整数");
        }
        return courseId;
    }

    private static void requireTraceId(String traceId) {
        if (traceId == null || traceId.isBlank() || traceId.length() > 64) {
            throw new BizException(ErrorCode.PARAM_INVALID, "traceId 必填且长度 ≤64");
        }
    }
}

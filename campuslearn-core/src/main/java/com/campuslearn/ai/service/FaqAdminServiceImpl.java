package com.campuslearn.ai.service;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.dto.FaqCreateCommand;
import com.campuslearn.ai.dto.FaqCreateRequest;
import com.campuslearn.ai.dto.FaqCreatedResult;
import com.campuslearn.ai.dto.FaqDeletedResult;
import com.campuslearn.ai.dto.FaqPageResult;
import com.campuslearn.ai.dto.FaqUpdateCommand;
import com.campuslearn.ai.dto.FaqUpdateRequest;
import com.campuslearn.ai.dto.FaqUpdatedResult;
import com.campuslearn.ai.vo.FaqCreatedVO;
import com.campuslearn.ai.vo.FaqDeletedVO;
import com.campuslearn.ai.vo.FaqUpdatedVO;
import com.campuslearn.ai.vo.FaqVO;
import com.campuslearn.common.api.PageGuard;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.trace.TraceContext;
import com.campuslearn.course.api.RagCourseDocumentApi;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * FAQ 运营应用服务实现（M2 T2.12，{@code Implements.md} v1.4 §9.3/§9.4）。
 *
 * <p>业务侧职责：鉴权（Controller {@code @PreAuthorize}）、courseId 存在性校验、分页守门、
 * 内部错误码脱敏映射、审计预留；FAQ 数据存 ai-service PG（内部 §11.8），变更即时生效。
 *
 * <p>写操作审计：M2 契约 §9.4 要求写操作审计（targetType=FAQ），M2 审计 action 清单尚未扩展
 * FAQ（§13 已实现 action 清单不含 FAQ），本轮不新增审计 action（避免契约外增量），登记为未决项。
 */
@Slf4j
@Service
public class FaqAdminServiceImpl implements FaqAdminService {

    private final InternalAiClient internalAiClient;
    private final RagCourseDocumentApi ragCourseDocumentApi;

    public FaqAdminServiceImpl(InternalAiClient internalAiClient,
                               RagCourseDocumentApi ragCourseDocumentApi) {
        this.internalAiClient = internalAiClient;
        this.ragCourseDocumentApi = ragCourseDocumentApi;
    }

    @Override
    public FaqCreatedVO create(FaqCreateRequest request) {
        validateCourseExists(request.courseId());
        FaqCreatedResult result;
        try {
            result = internalAiClient.createFaq(new FaqCreateCommand(
                    request.question().trim(), request.answer().trim(), request.courseId(),
                    request.enabled()));
        } catch (RuntimeException e) {
            throw forwardError(e, "create faq");
        }
        log.info("faq created faqId={} courseId={} traceId={}",
                result.faqId(), request.courseId(), TraceContext.currentTraceId());
        return new FaqCreatedVO(result.faqId());
    }

    @Override
    public PageResult<FaqVO> list(Long courseId, int page, int pageSize) {
        PageGuard.validate(page, pageSize);
        validateCourseExists(courseId);
        FaqPageResult result;
        try {
            result = internalAiClient.listFaqPage(courseId, null, page, pageSize);
        } catch (RuntimeException e) {
            throw forwardError(e, "list faq");
        }
        List<FaqVO> records = result.faqs() == null ? List.of()
                : result.faqs().stream()
                        .map(item -> new FaqVO(item.faqId(), item.question(), item.answer(),
                                item.courseId(), item.enabled(), item.createdAt(), item.updatedAt()))
                        .toList();
        long total = result.total() == null ? records.size() : result.total();
        long effectivePage = result.page() == null ? page : result.page();
        long effectivePageSize = result.pageSize() == null ? pageSize : result.pageSize();
        long totalPages = result.totalPages() == null
                ? (total == 0 ? 0 : (total + effectivePageSize - 1) / effectivePageSize)
                : result.totalPages();
        return new PageResult<>(records, effectivePage, effectivePageSize, total, totalPages);
    }

    @Override
    public FaqUpdatedVO update(long faqId, FaqUpdateRequest request) {
        if (faqId <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "faqId 必须为正整数");
        }
        validateCourseExists(request.courseId());
        boolean enabled = request.enabled() == null || request.enabled();
        FaqUpdatedResult result;
        try {
            result = internalAiClient.updateFaq(faqId, new FaqUpdateCommand(
                    request.question().trim(), request.answer().trim(), request.courseId(), enabled));
        } catch (RuntimeException e) {
            throw forwardError(e, "update faq");
        }
        log.info("faq updated faqId={} courseId={} enabled={} traceId={}",
                faqId, request.courseId(), enabled, TraceContext.currentTraceId());
        return new FaqUpdatedVO(result.faqId(), result.updatedAt());
    }

    @Override
    public FaqDeletedVO delete(long faqId) {
        if (faqId <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "faqId 必须为正整数");
        }
        FaqDeletedResult result;
        try {
            result = internalAiClient.deleteFaq(faqId);
        } catch (RuntimeException e) {
            throw forwardError(e, "delete faq");
        }
        log.info("faq deleted faqId={} traceId={}", faqId, TraceContext.currentTraceId());
        return new FaqDeletedVO(result.faqId(), true);
    }

    // ------------------------------------------------------------------ helpers

    /** 有课程归属的 FAQ 必须对应真实课程（契约 §11.8.2「有值须对应课程（业务侧校验）」）。 */
    private void validateCourseExists(Long courseId) {
        if (courseId != null) {
            ragCourseDocumentApi.requireCourse(courseId);
        }
    }

    private RuntimeException forwardError(RuntimeException cause, String action) {
        log.warn("faq forward failed action={} traceId={} error={}",
                action, TraceContext.currentTraceId(), cause.getClass().getSimpleName());
        return AiForwardErrors.map(cause);
    }
}

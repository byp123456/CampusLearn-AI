package com.campuslearn.ai.rag.status;

import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.rag.status.api.dto.RagCourseStatusRequest;
import com.campuslearn.ai.rag.status.api.dto.RagCourseStatusResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 课程上下架状态同步应用服务（{@code Implements.md} v1.4 §11.7.2）。
 *
 * <p>检索侧过滤（{@code onShelfOnly=true}）读取同一 {@code rag_course_status} 表；
 * 写入后检索立即生效（T+5min SLO 内）。同步轻量写，无远程调用。
 */
@Slf4j
@Service
public class RagCourseStatusService {

    private final RagCourseStatusRepository repository;

    public RagCourseStatusService(RagCourseStatusRepository repository) {
        this.repository = repository;
    }

    /**
     * 幂等 upsert 课程上架状态（LWW）。
     *
     * @throws BizException {@code 1001} courseId/onShelf/traceId 非法
     */
    public RagCourseStatusResponse sync(RagCourseStatusRequest request) {
        if (request == null || request.courseId() == null || request.courseId() <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "courseId 必须为正整数");
        }
        if (request.onShelf() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "onShelf 必填");
        }
        String traceId = request.traceId();
        if (traceId == null || traceId.isBlank() || traceId.length() > 64) {
            throw new BizException(ErrorCode.PARAM_INVALID, "traceId 必填且长度 ≤64");
        }
        repository.upsert(request.courseId(), request.onShelf());
        log.info("rag course status synced courseId={} onShelf={} traceId={}",
                request.courseId(), request.onShelf(), traceId);
        return new RagCourseStatusResponse(request.courseId(), request.onShelf());
    }
}

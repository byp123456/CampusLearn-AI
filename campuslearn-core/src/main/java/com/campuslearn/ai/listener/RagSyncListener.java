package com.campuslearn.ai.listener;

import com.campuslearn.ai.sync.RagSyncDispatcher;
import com.campuslearn.common.trace.TraceContext;
import com.campuslearn.course.api.CourseDocumentDeletedEvent;
import com.campuslearn.course.api.CourseStatusChangedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 课程/RAG 同步监听器（M2 T2.11，G5 MAJ-03 异步化）：课程业务事务提交后把 ai-service 内部接口调用
 * 提交给 {@link RagSyncDispatcher} 异步执行，AFTER_COMMIT 回调<b>立即返回</b>，失败/超时只 warn。
 *
 * <ul>
 *   <li>课程上下架 {@link CourseStatusChangedEvent} → {@code POST /internal/v1/rag/course-status}
 *       （§11.7.2，检索 T+5min SLO）；</li>
 *   <li>课程文档删除 {@link CourseDocumentDeletedEvent} → {@code DELETE /internal/v1/rag/documents/{documentId}}
 *       （§11.7.1，检索 T+1min SLO）。</li>
 * </ul>
 *
 * <p>事务边界（AGENTS §5.1 / RED-07）：监听器在 {@code AFTER_COMMIT} 阶段执行，远程调用绝不在业务事务内；
 * 异步任务的有界线程池/超时见 {@code app.ai.sync.*}（{@link com.campuslearn.ai.sync.RagSyncProperties}）。
 * 异步语义为“尽力同步”：提交/失败/超时只记录 warn，主业务（下架/删除）不受影响；本轮不引入 outbox
 * 重试，失败补偿依赖人工重试或后续对账任务（G7 登记风险）。
 */
@Slf4j
@Component
public class RagSyncListener {

    private static final String COURSE_STATUS = "course-status";
    private static final String DOCUMENT_DELETE = "document-delete";

    private final RagSyncDispatcher ragSyncDispatcher;

    public RagSyncListener(RagSyncDispatcher ragSyncDispatcher) {
        this.ragSyncDispatcher = ragSyncDispatcher;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onCourseStatusChanged(CourseStatusChangedEvent event) {
        submit(COURSE_STATUS, () -> ragSyncDispatcher.submitCourseStatus(
                event.courseId(), event.onShelf(), TraceContext.currentTraceId()));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onCourseDocumentDeleted(CourseDocumentDeletedEvent event) {
        submit(DOCUMENT_DELETE, () -> ragSyncDispatcher.submitDocumentDelete(
                event.documentId(), TraceContext.currentTraceId()));
    }

    /**
     * 防御式提交：AFTER_COMMIT 回调抛异常会把“事务已提交”的操作变成接口 500，
     * 因此任何提交期异常都只 warn（异步任务本身在独立线程执行，异常不会回传）。
     */
    private void submit(String action, Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            log.warn("rag sync async submit failed（不阻塞主业务）action={} traceId={} error={}",
                    action, TraceContext.currentTraceId(), e.getClass().getSimpleName());
        }
    }
}

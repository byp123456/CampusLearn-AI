package com.campuslearn.ai.listener;

import com.campuslearn.ai.sync.RagSyncDispatcher;
import com.campuslearn.common.trace.TraceContext;
import com.campuslearn.course.api.CourseDocumentDeletedEvent;
import com.campuslearn.course.api.CourseStatusChangedEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.verify;

/**
 * M2 T2.11 / G5 MAJ-03 异步同步监听器单元测试：AFTER_COMMIT 监听器只提交任务（不直接阻塞调用 ai-service）；
 * 提交期异常被吞掉只 warn（主业务已提交，不得因异步同步失败报错）。
 */
@ExtendWith(MockitoExtension.class)
class RagSyncListenerTest {

    private static final String TRACE_ID = "trace-rag-sync-0001";

    @Mock
    private RagSyncDispatcher ragSyncDispatcher;

    private RagSyncListener listener;

    @BeforeEach
    void setUp() {
        listener = new RagSyncListener(ragSyncDispatcher);
        TraceContext.set(TRACE_ID);
    }

    @AfterEach
    void tearDown() {
        TraceContext.clear();
    }

    @Test
    @DisplayName("课程上下架事件 → 提交异步 course-status 任务（onShelf 与 traceId 透传），不在此处远程调用")
    void courseStatusChangedSubmitsAsyncTask() {
        listener.onCourseStatusChanged(new CourseStatusChangedEvent(1L, false));

        verify(ragSyncDispatcher).submitCourseStatus(eq(1L), eq(false), eq(TRACE_ID));
    }

    @Test
    @DisplayName("文档删除事件 → 提交异步 document-delete 任务（documentId 与 traceId 透传）")
    void documentDeletedSubmitsAsyncTask() {
        listener.onCourseDocumentDeleted(new CourseDocumentDeletedEvent(1L, 7L));

        verify(ragSyncDispatcher).submitDocumentDelete(eq(7L), eq(TRACE_ID));
    }

    @Test
    @DisplayName("异步任务提交失败 → 仅 warn，不向 AFTER_COMMIT 回调抛异常（主业务已提交）")
    void submitFailureIsSwallowed() {
        doThrow(new IllegalStateException("executor closed"))
                .when(ragSyncDispatcher).submitCourseStatus(1L, false, TRACE_ID);
        doThrow(new IllegalStateException("executor closed"))
                .when(ragSyncDispatcher).submitDocumentDelete(7L, TRACE_ID);

        assertDoesNotThrow(() -> listener.onCourseStatusChanged(new CourseStatusChangedEvent(1L, false)));
        assertDoesNotThrow(() -> listener.onCourseDocumentDeleted(new CourseDocumentDeletedEvent(1L, 7L)));

        verify(ragSyncDispatcher).submitCourseStatus(1L, false, TRACE_ID);
        verify(ragSyncDispatcher).submitDocumentDelete(7L, TRACE_ID);
    }

    @Test
    @DisplayName("无 traceId 上下文（单元测试/非 Web 链路）时提交仍不抛异常")
    void submitWithoutTraceContextIsSafe() {
        TraceContext.clear();

        assertDoesNotThrow(() -> listener.onCourseStatusChanged(new CourseStatusChangedEvent(2L, true)));
        verify(ragSyncDispatcher).submitCourseStatus(eq(2L), eq(true), any());
    }
}

package com.campuslearn.ai.sync;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.dto.CourseStatusResult;
import com.campuslearn.ai.dto.RagDocumentDeleteResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * M2 G5 MAJ-03 异步同步执行器单元测试：
 * 提交立即返回、远程调用最终执行、失败只 warn、单次调用有界超时、队列满拒绝不回压。
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class RagSyncDispatcherTest {

    private static final String TRACE_ID = "trace-rag-dispatch-0001";

    @Mock
    private InternalAiClient internalAiClient;

    private RagSyncDispatcher dispatcher;
    private final CountDownLatch release = new CountDownLatch(1);

    @AfterEach
    void tearDown() {
        release.countDown();
        if (dispatcher != null) {
            dispatcher.close();
        }
    }

    @Test
    @DisplayName("提交课程状态同步立即返回（客户端阻塞时），客户端最终被调用")
    void submitReturnsImmediatelyAndEventuallyInvokesClient() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        when(internalAiClient.ragCourseStatus(9L, true)).thenAnswer(invocation -> {
            started.countDown();
            release.await(5, TimeUnit.SECONDS);
            return new CourseStatusResult(9L, true);
        });
        dispatcher = newDispatcher(defaults());

        long startNanos = System.nanoTime();
        dispatcher.submitCourseStatus(9L, true, TRACE_ID);
        long elapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;

        assertThat(elapsedMillis).as("提交必须立即返回（不等待远程调用）").isLessThan(500L);
        assertThat(started.await(2, TimeUnit.SECONDS)).as("客户端最终应被异步调用").isTrue();
        release.countDown();
        verify(internalAiClient, timeout(2000)).ragCourseStatus(9L, true);
    }

    @Test
    @DisplayName("远程调用失败只 warn：提交不抛异常，客户端仍被调用")
    void remoteFailureOnlyWarns() {
        when(internalAiClient.deleteRagDocument(42L))
                .thenThrow(new IllegalStateException("ai-service down"));
        dispatcher = newDispatcher(defaults());

        assertDoesNotThrow(() -> dispatcher.submitDocumentDelete(42L, TRACE_ID));
        verify(internalAiClient, timeout(2000)).deleteRagDocument(42L);
    }

    @Test
    @DisplayName("单次远程调用有界超时：超时中断并 warn，不阻塞提交方、不占用调用线程")
    void slowRemoteCallIsBoundedByTimeout(CapturedOutput output) throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        when(internalAiClient.deleteRagDocument(7L)).thenAnswer(invocation -> {
            started.countDown();
            release.await(5, TimeUnit.SECONDS);
            return new RagDocumentDeleteResult(7L, true, "2026-12-03T10:00:00+08:00");
        });
        dispatcher = newDispatcher(new RagSyncProperties(true, 1, 8, 200, 0, 1000));

        long startNanos = System.nanoTime();
        dispatcher.submitDocumentDelete(7L, TRACE_ID);
        long elapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;

        assertThat(elapsedMillis).as("提交必须立即返回").isLessThan(500L);
        assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
        awaitUntil(() -> output.getOut().contains("rag sync timeout"), 3000);
    }

    @Test
    @DisplayName("有界队列满时拒绝新任务并 warn：提交不抛异常、被拒绝任务不执行")
    void saturatedQueueRejectsWithoutBlocking() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        when(internalAiClient.ragCourseStatus(anyLong(), anyBoolean())).thenAnswer(invocation -> {
            started.countDown();
            release.await(5, TimeUnit.SECONDS);
            return new CourseStatusResult(1L, true);
        });
        dispatcher = newDispatcher(new RagSyncProperties(true, 1, 1, 5000, 0, 1000));

        dispatcher.submitCourseStatus(1L, true, TRACE_ID);
        assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
        dispatcher.submitCourseStatus(2L, true, TRACE_ID);
        assertDoesNotThrow(() -> dispatcher.submitCourseStatus(3L, true, TRACE_ID));

        release.countDown();
        verify(internalAiClient, timeout(2000).times(2)).ragCourseStatus(anyLong(), anyBoolean());
        verify(internalAiClient, never()).ragCourseStatus(3L, true);
    }

    @Test
    @DisplayName("enabled=false 时紧急停用：丢弃同步任务（warn），不调用 ai-service")
    void disabledDropsWithoutCalling() throws Exception {
        dispatcher = newDispatcher(new RagSyncProperties(false, 1, 4, 1000, 0, 1000));

        dispatcher.submitCourseStatus(1L, true, TRACE_ID);
        dispatcher.submitDocumentDelete(2L, TRACE_ID);
        Thread.sleep(200L);

        verify(internalAiClient, never()).ragCourseStatus(anyLong(), anyBoolean());
        verify(internalAiClient, never()).deleteRagDocument(anyLong());
    }

    // ------------------------------------------------------------------ helpers

    private RagSyncDispatcher newDispatcher(RagSyncProperties properties) {
        return new RagSyncDispatcher(internalAiClient, properties);
    }

    private static RagSyncProperties defaults() {
        return new RagSyncProperties(true, 2, 64, 5000, 60, 1000);
    }

    private static void awaitUntil(BooleanSupplier condition, long timeoutMillis) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(20L);
        }
        fail("等待条件超时：" + timeoutMillis + "ms");
    }
}

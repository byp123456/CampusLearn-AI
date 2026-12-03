package com.campuslearn.ai.rag.ingest;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 启动恢复（REQ R-3）：服务重启后把上次进程中断遗留的 {@code PROCESSING} 入库任务统一落定为
 * {@code FAILED / TIMEOUT / retryable=TRUE}，避免任务永久悬挂。
 *
 * <p>语义与依据：
 * <ul>
 *   <li>{@code PROCESSING} 只存在于执行线程内存态；进程重启后该线程已不存在，任务永远不会再被推进
 *       → 必须落定为可重试失败，否则查询接口会永久返回 PROCESSING；</li>
 *   <li>落定为 {@code TIMEOUT + retryable=true} 后，同一 {@code documentId+contentHash} 再次登记会走
 *       {@link RagIngestRegistrar} 的 FAILED(retryable) 原地重跑（taskId/version 不变），无需业务侧重创建；</li>
 *   <li>不会产生半成品文档：成功写入是单事务（见 {@link RagIngestWriteService}），进程崩溃时未提交事务
 *       已被 PG 回滚；执行线程在事务提交前中断也不会留下 doc/chunk；</li>
 *   <li>幂等：单条条件 UPDATE 只匹配 {@code status='PROCESSING'}，正常终态任务不受影响；
 *       启动/重复调用多次结果一致。错误文案为固定脱敏短句（不落堆栈/URL 参数/密钥，AGENTS §5.3）；</li>
 *   <li>只更新 {@code ingest_tasks}，不触碰 {@code rag_documents}/{@code rag_chunks}；</li>
 *   <li>适用范围：当前 M2 单实例部署（一个 ai-service 独占自己的 PG 库）。若后续 ai-service 水平扩容，
 *       多实例共享同一库时启动恢复可能误杀其他实例正在执行的任务，需要按实例归属/心跳过滤（T2.11+）。</li>
 * </ul>
 */
@Slf4j
@Component
public class RagIngestRecovery {

    /**
     * 重启中断的统一失败文案：单行、脱敏、可对业务侧展示（≤500，无堆栈/密钥）。
     * 明确提示“可能已部分执行”，业务侧重试时按同 hash 幂等（不会重复新增版本）。
     */
    static final String RESTART_INTERRUPTED_MESSAGE = "服务重启中断，可重试（可能已部分执行）";

    private final RagIngestRepository repository;

    public RagIngestRecovery(RagIngestRepository repository) {
        this.repository = repository;
    }

    /** Spring 上下文就绪（Web 容器已启动）后执行一次启动恢复。 */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        recoverStaleProcessingTasks();
    }

    /**
     * 恢复方法（启动事件与测试共用）：把残留 PROCESSING 任务落定为 FAILED/TIMEOUT/可重试。
     *
     * @return 本次被落定的遗留任务数（0 = 无遗留任务，幂等）
     */
    public int recoverStaleProcessingTasks() {
        int recovered = repository.failStaleProcessingTasks(RESTART_INTERRUPTED_MESSAGE);
        if (recovered > 0) {
            log.warn("startup recovery: marked {} stale PROCESSING ingest task(s) as FAILED/TIMEOUT retryable=true",
                    recovered);
        } else {
            log.info("startup recovery: no stale PROCESSING ingest task");
        }
        return recovered;
    }
}

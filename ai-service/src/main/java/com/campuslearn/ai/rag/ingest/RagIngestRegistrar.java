package com.campuslearn.ai.rag.ingest;

import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.rag.ingest.api.dto.RagIngestRequest;
import com.campuslearn.ai.rag.ingest.RagIngestRepository.NewIngestTask;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * 入库任务登记（同步、事务内）：幂等收敛 + 版本分配 + 请求快照落库。
 *
 * <p>幂等/版本规则（契约 {@code Implements.md} v1.4 §11.4、AC-M2-03）：
 * <ol>
 *   <li>同 {@code documentId+contentHash} 已存在任务 → 返回原 taskId（严格幂等，不重复执行）；
 *       原任务 FAILED 且 retryable=true → 原地重置为 PROCESSING 重跑（taskId/version 不变）；</li>
 *   <li>同 hash 任务为 SUCCESS 时按该任务 version 对应 {@code rag_documents} 版本状态区分：
 *       ACTIVE → 真正幂等回放（不调度执行）；
 *       SUPERSEDED（A→B→A：内容被新 hash 取代后又回退）→ **重新激活该版本**：当前 ACTIVE 版本置
 *       SUPERSEDED、该版本置 ACTIVE，不新增 task/version/chunk，也不重新下载/解析/embedding，
 *       返回原 taskId + SUCCESS（不调度执行）；
 *       DELETED → 3001（与入口 DELETED 检查一致）；</li>
 *   <li>contentHash 变化 → 新任务，version = 旧 max(version) + 1（成功写入时在写事务内按
 *       {@code pg_advisory_xact_lock} 重新计算，旧 ACTIVE 版本置 SUPERSEDED）；</li>
 *   <li>同 hash 并发登记：唯一索引 {@code uk_ingest_tasks_document_hash} 裁决，
 *       冲突方 {@code INSERT ... ON CONFLICT DO NOTHING} 后回查返回原任务；</li>
 *   <li>文档已 DELETED → 3001。</li>
 * </ol>
 *
 * <p>加锁顺序：登记事务先取 {@code pg_advisory_xact_lock(document_id)}，再判定/回放任务，
 * 与 {@link RagIngestWriteService}（先文档锁、后任务行锁）统一，保证「回放判定 + 重新激活」
 * 与并发的版本成功写入互斥（避免多 ACTIVE / ABBA 死锁）。
 *
 * <p>事务边界：本类只做登记（短事务），下载/解析/embedding/写 chunk 一律在事务外由异步线程执行
 * （AGENTS §5.1：远程调用不得放在事务内）。
 */
@Slf4j
@Service
public class RagIngestRegistrar {

    private static final int TASK_ID_LENGTH = 36;
    private static final String TASK_ID_PREFIX = "rag-";

    private final RagIngestRepository repository;

    public RagIngestRegistrar(RagIngestRepository repository) {
        this.repository = repository;
    }

    /**
     * 登记结果。
     *
     * @param taskId           任务 ID
     * @param status           调用方应返回的当前状态（首次登记为 PROCESSING）
     * @param scheduleExecution 是否需要提交异步执行（幂等重放/并发落败方不重复执行）
     */
    public record RegistrationResult(String taskId, IngestStatus status, boolean scheduleExecution) {
    }

    @Transactional
    public RegistrationResult register(RagIngestRequest request, int chunkSize, int chunkOverlap) {
        if (repository.isDocumentDeleted(request.documentId())) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "文档已删除，需先恢复/重建后再入库");
        }

        // 文档级事务锁：与 RagIngestWriteService 统一「先文档锁、后任务行锁」的加锁顺序。
        // 用同一把 pg_advisory_xact_lock(document_id) 串行化同文档的登记/回放/版本写入，
        // 使 A→B→A 回放时的「读版本状态 + 切换 ACTIVE/SUPERSEDED」与并发新版本写入互斥。
        repository.lockDocument(request.documentId());

        Optional<IngestTask> existing =
                repository.findTaskByDocumentAndHash(request.documentId(), request.contentHash());
        if (existing.isPresent()) {
            return resolveExisting(existing.get());
        }

        int version = repository.maxDocumentVersion(request.documentId()) + 1;
        String taskId = newTaskId();
        boolean inserted = repository.insertTaskIfAbsent(new NewIngestTask(
                taskId,
                request.documentId(),
                request.courseId(),
                request.fileId(),
                request.fileType(),
                request.sourceUrl(),
                request.title(),
                request.contentHash(),
                version,
                chunkSize,
                chunkOverlap,
                request.traceId()));
        if (!inserted) {
            // 并发同 hash：唯一索引已裁决，另一方回查返回原任务（严格幂等）
            IngestTask concurrent = repository
                    .findTaskByDocumentAndHash(request.documentId(), request.contentHash())
                    .orElseThrow(() -> new BizException(ErrorCode.BUSINESS_CONFLICT, "入库登记并发冲突，请重试"));
            log.info("ingest registration converged by unique index documentId={} existingTaskId={}",
                    request.documentId(), concurrent.taskId());
            return resolveExisting(concurrent);
        }
        log.info("ingest task registered taskId={} documentId={} version={} fileType={} chunkSize={} chunkOverlap={}",
                taskId, request.documentId(), version, request.fileType(), chunkSize, chunkOverlap);
        return new RegistrationResult(taskId, IngestStatus.PROCESSING, true);
    }

    /**
     * 已存在同 {@code documentId+contentHash} 任务时的收敛（调用方已持 document 级 advisory lock）。
     */
    private RegistrationResult resolveExisting(IngestTask task) {
        if (task.status() == IngestStatus.FAILED && task.retryable()) {
            if (repository.resetFailedToProcessing(task.taskId())) {
                log.info("ingest task retry in place taskId={} documentId={} version={}",
                        task.taskId(), task.documentId(), task.version());
                return new RegistrationResult(task.taskId(), IngestStatus.PROCESSING, true);
            }
            // 已被并发请求重置/落定：回查当前状态，不重复调度
            IngestTask latest = repository.findTask(task.taskId()).orElse(task);
            return new RegistrationResult(latest.taskId(), latest.status(), false);
        }
        if (task.status() == IngestStatus.SUCCESS) {
            return resolveSuccessReplay(task);
        }
        log.info("ingest idempotent replay taskId={} documentId={} status={}",
                task.taskId(), task.documentId(), task.status());
        return new RegistrationResult(task.taskId(), task.status(), false);
    }

    /**
     * SUCCESS 任务的幂等回放（AC-M2-03 + T2.4 修复轮 REQ R-5：contentHash 回退 A→B→A 重新激活）：
     * <ul>
     *   <li>task.version 对应版本仍为 ACTIVE → 真正幂等回放，不重复执行；</li>
     *   <li>版本已 SUPERSEDED（曾被 B 取代，现再次上报 A）→ 重新激活：当前 ACTIVE 版本（B）置
     *       SUPERSEDED、该版本（A）置 ACTIVE；不新增 task/version/chunk，不重新下载/解析/embedding，
     *       返回原 taskId + SUCCESS 且不调度执行；</li>
     *   <li>版本为 DELETED → 3001（与入口 DELETED 检查一致；入口已拦截，此处为防御性兜底）；</li>
     *   <li>版本行缺失（V2 之前的存量任务数据）→ 告警并按幂等回放返回原任务状态（无法安全重新激活）。</li>
     * </ul>
     * 并发安全：本方法在同一登记事务内、持 {@code pg_advisory_xact_lock(document_id)} 时执行，
     * 与 {@link RagIngestWriteService} 的版本写入互斥。
     */
    private RegistrationResult resolveSuccessReplay(IngestTask task) {
        Optional<RagDocumentStatus> versionStatus =
                repository.findDocumentVersionStatus(task.documentId(), task.version());
        if (versionStatus.isEmpty()) {
            log.warn("ingest idempotent replay: rag_documents version missing documentId={} version={} taskId={}",
                    task.documentId(), task.version(), task.taskId());
            return new RegistrationResult(task.taskId(), IngestStatus.SUCCESS, false);
        }
        return switch (versionStatus.get()) {
            case ACTIVE -> {
                log.info("ingest idempotent replay taskId={} documentId={} version={}",
                        task.taskId(), task.documentId(), task.version());
                yield new RegistrationResult(task.taskId(), IngestStatus.SUCCESS, false);
            }
            case SUPERSEDED -> {
                if (!repository.reactivateDocumentVersion(task.documentId(), task.version())) {
                    // 持文档锁时不可达：目标版本已被并发改变。保持幂等语义，按原任务状态返回（不调度执行）
                    log.warn("ingest replay re-activate skipped: version no longer SUPERSEDED taskId={} "
                            + "documentId={} version={}", task.taskId(), task.documentId(), task.version());
                } else {
                    log.info("ingest replay re-activated superseded version taskId={} documentId={} version={}",
                            task.taskId(), task.documentId(), task.version());
                }
                yield new RegistrationResult(task.taskId(), IngestStatus.SUCCESS, false);
            }
            case DELETED -> throw new BizException(ErrorCode.RESOURCE_NOT_FOUND,
                    "文档已删除，需先恢复/重建后再入库");
        };
    }

    /** taskId 形如 {@code rag-<32 hex>}（36 字符，≤40）。 */
    static String newTaskId() {
        String uuid = UUID.randomUUID().toString().replace("-", "");
        String taskId = TASK_ID_PREFIX + uuid;
        if (taskId.length() != TASK_ID_LENGTH) {
            throw new IllegalStateException("unexpected taskId length: " + taskId.length());
        }
        return taskId;
    }
}

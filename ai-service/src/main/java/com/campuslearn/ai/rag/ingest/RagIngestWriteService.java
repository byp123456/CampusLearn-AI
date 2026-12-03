package com.campuslearn.ai.rag.ingest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 入库成功/失败落库（事务边界集中在此，满足“doc+chunks+旧版 SUPERSEDED+任务 SUCCESS 同事务”）。
 *
 * <p>成功写入顺序（单一事务，任一失败整体回滚，不会出现半写文档/半套 chunk）：
 * <ol>
 *   <li>读任务快照取 documentId（不加行锁）→ {@code pg_advisory_xact_lock(document_id)}：
 *       与登记事务（{@link RagIngestRegistrar}）统一「先文档锁、后任务行锁」的加锁顺序，避免 ABBA 死锁；</li>
 *   <li>锁定任务行并确认仍为 PROCESSING（防重复执行/已失败落定）；</li>
 *   <li>version = 当前 max(version)+1（并发不同 hash 时后到者为 +1，契约允许的版本推进）；</li>
 *   <li>插入 rag_documents(ACTIVE, chunk_count) → 批量插入 rag_chunks；</li>
 *   <li>旧 ACTIVE 版本置 SUPERSEDED（旧 chunk 保留供审计，检索只查 ACTIVE）；</li>
 *   <li>任务置 SUCCESS（chunk_count/version）。</li>
 * </ol>
 */
@Slf4j
@Service
public class RagIngestWriteService {

    /** error_message 列长 500；脱敏后截断，避免超长/换行污染。 */
    private static final int MAX_ERROR_MESSAGE_LENGTH = 500;

    private final RagIngestRepository repository;
    private final ObjectMapper objectMapper;

    public RagIngestWriteService(RagIngestRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    /**
     * 成功写入（事务内）。返回实际落库版本号。
     *
     * @throws IngestFailureException DB 写入失败（STORAGE_FAILED, retryable=true）
     */
    @Transactional
    public int writeSuccess(IngestTask task, List<String> chunks, List<float[]> embeddings) {
        // 加锁顺序与登记事务（RagIngestRegistrar）统一：先文档 advisory lock、后任务行锁。
        // 登记事务持文档锁后可能更新任务行（FAILED→PROCESSING 原地重跑）或切换版本状态；
        // 若本事务先取任务行锁再等文档锁，两者并发时形成 ABBA 死锁（PG 会主动 abort 一方）。
        IngestTask snapshot = repository.findTask(task.taskId())
                .orElseThrow(() -> new IngestFailureException(
                        IngestFailCode.STORAGE_FAILED, true, "入库任务不存在"));
        repository.lockDocument(snapshot.documentId());
        IngestTask locked = repository.findTaskForUpdate(task.taskId())
                .orElseThrow(() -> new IngestFailureException(
                        IngestFailCode.STORAGE_FAILED, true, "入库任务不存在"));
        if (locked.status() != IngestStatus.PROCESSING) {
            log.info("skip ingest write: task not PROCESSING taskId={} status={}",
                    locked.taskId(), locked.status());
            return locked.version();
        }
        if (locked.fileType() == null) {
            throw new IngestFailureException(IngestFailCode.PARSE_FAILED, false, "任务缺少文件类型快照");
        }
        // T2.11：文档可能在任务执行期间被软删（业务侧删除后调 §11.7.1）。删除是检索事实源，
        // 不允许在途任务把文档重新写成 ACTIVE（否则删除后仍可被检索命中，违反 §17.4 SLO）。
        if (repository.isDocumentDeleted(locked.documentId())) {
            throw new IngestFailureException(IngestFailCode.STORAGE_FAILED, false, "文档已删除，停止入库");
        }

        int version = repository.maxDocumentVersion(locked.documentId()) + 1;
        long ragDocumentId = repository.insertDocumentVersion(locked, version, chunks.size());
        repository.batchInsertChunks(ragDocumentId, locked.courseId(), chunks, embeddings,
                buildMetadataJson(locked));
        repository.supersedeOtherActiveVersions(locked.documentId(), ragDocumentId);
        repository.updateTaskSuccess(locked.taskId(), chunks.size(), version);
        return version;
    }

    /**
     * 失败落定（独立短事务）：只更新任务为 FAILED，不产生 doc/chunks（成功写入事务已回滚）。
     */
    @Transactional
    public void markFailed(String taskId, IngestFailCode failCode, boolean retryable, String errorMessage) {
        int updated = repository.updateTaskFailed(taskId, failCode, retryable, sanitize(errorMessage));
        if (updated == 0) {
            log.warn("skip markFailed: task is not PROCESSING taskId={} failCode={}", taskId, failCode);
        }
    }

    private String buildMetadataJson(IngestTask task) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("documentId", task.documentId());
        metadata.put("fileId", task.fileId());
        metadata.put("title", task.title());
        try {
            return objectMapper.writeValueAsString(metadata);
        } catch (JsonProcessingException e) {
            throw new IngestFailureException(IngestFailCode.STORAGE_FAILED, true, "chunk 元数据序列化失败", e);
        }
    }

    /** 脱敏/截断：仅保留单行短文案，不落 URL 参数、堆栈、密钥（RED-06/AGENTS §5.3）。 */
    static String sanitize(String message) {
        if (message == null || message.isBlank()) {
            return null;
        }
        String singleLine = message.replaceAll("[\\r\\n\\t]+", " ").trim();
        return singleLine.length() <= MAX_ERROR_MESSAGE_LENGTH
                ? singleLine
                : singleLine.substring(0, MAX_ERROR_MESSAGE_LENGTH);
    }
}

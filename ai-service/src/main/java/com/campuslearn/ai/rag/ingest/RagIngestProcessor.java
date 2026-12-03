package com.campuslearn.ai.rag.ingest;

import com.campuslearn.ai.common.trace.TraceContext;
import com.campuslearn.ai.config.RagIngestProperties;
import com.campuslearn.ai.rag.ingest.chunk.TextChunker;
import com.campuslearn.ai.rag.ingest.download.DownloadedDocument;
import com.campuslearn.ai.rag.ingest.download.SourceDocumentDownloader;
import com.campuslearn.ai.rag.ingest.embed.ChunkEmbeddingService;
import com.campuslearn.ai.rag.ingest.parse.DocumentParser;
import com.campuslearn.ai.rag.ingest.parse.ParsedDocument;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 异步入库执行管道（下载 → 解析 → 切分 → embedding → 事务写入）。
 *
 * <p>失败契约（契约 §11.5）：
 * <ul>
 *   <li>任务终态必须落库：任何异常都被捕获并写 FAILED（failCode/retryable/脱敏 error_message），
 *       **不吞异常**——完整堆栈入日志（含 traceId），DB 只存单行短文案；</li>
 *   <li>成功写入是单事务（见 {@link RagIngestWriteService}），失败只落任务 FAILED，
 *       不产生 half doc/chunks；</li>
 *   <li>后台线程 MDC 注入任务 traceId，保证日志可串联（AC-M2-09 预留）。</li>
 * </ul>
 */
@Slf4j
@Component
public class RagIngestProcessor {

    private final RagIngestRepository repository;
    private final RagIngestProperties properties;
    private final SourceDocumentDownloader downloader;
    private final DocumentParser parser;
    private final ChunkEmbeddingService embeddingService;
    private final RagIngestWriteService writeService;

    public RagIngestProcessor(RagIngestRepository repository,
                              RagIngestProperties properties,
                              SourceDocumentDownloader downloader,
                              DocumentParser parser,
                              ChunkEmbeddingService embeddingService,
                              RagIngestWriteService writeService) {
        this.repository = repository;
        this.properties = properties;
        this.downloader = downloader;
        this.parser = parser;
        this.embeddingService = embeddingService;
        this.writeService = writeService;
    }

    /**
     * 执行一个已登记任务；任务不存在/已非 PROCESSING 时直接跳过（幂等，防重复调度）。
     */
    public void process(String taskId) {
        IngestTask task = repository.findTask(taskId).orElse(null);
        if (task == null) {
            log.error("ingest task not found taskId={}", taskId);
            return;
        }
        if (task.status() != IngestStatus.PROCESSING) {
            log.info("skip ingest process: task not PROCESSING taskId={} status={}", taskId, task.status());
            return;
        }
        String traceId = task.traceId() == null || task.traceId().isBlank()
                ? task.taskId()
                : task.traceId();
        try (MDC.MDCCloseable ignored = MDC.putCloseable(TraceContext.MDC_KEY, traceId)) {
            execute(task);
        }
    }

    private void execute(IngestTask task) {
        try {
            DownloadedDocument downloaded = downloader.download(task.sourceUrl());
            ParsedDocument parsed = parser.parse(downloaded.content(), task.fileType());
            List<String> chunks = TextChunker.split(parsed.text(), task.chunkSize(), task.chunkOverlap());
            if (chunks.isEmpty()) {
                throw new IngestFailureException(IngestFailCode.PARSE_FAILED, false, "文档切分结果为空");
            }
            if (chunks.size() > properties.getMaxChunks()) {
                throw new IngestFailureException(IngestFailCode.PARSE_FAILED, false,
                        "切分块数超过上限 " + properties.getMaxChunks());
            }
            List<float[]> embeddings = embeddingService.embedAll(chunks);
            int version = writeService.writeSuccess(task, chunks, embeddings);
            log.info("ingest success taskId={} documentId={} fileType={} segments={} chunks={} version={}",
                    task.taskId(), task.documentId(), task.fileType(), parsed.segments(),
                    chunks.size(), version);
        } catch (IngestFailureException e) {
            log.warn("ingest failed taskId={} documentId={} failCode={} retryable={} reason={}",
                    task.taskId(), task.documentId(), e.failCode(), e.retryable(), e.getMessage(), e);
            markFailedSafely(task.taskId(), e.failCode(), e.retryable(), e.getMessage());
        } catch (RuntimeException e) {
            // 非预期异常：DB/网络/程序缺陷，按存储失败可重试落定；完整堆栈仅入日志
            log.error("ingest crashed taskId={} documentId={}", task.taskId(), task.documentId(), e);
            markFailedSafely(task.taskId(), IngestFailCode.STORAGE_FAILED, true, "入库处理异常，请重试");
        }
    }

    private void markFailedSafely(String taskId, IngestFailCode failCode, boolean retryable, String message) {
        try {
            writeService.markFailed(taskId, failCode, retryable, message);
        } catch (RuntimeException e) {
            // 失败落定本身失败：必须记录（禁止空吞），任务可能停在 PROCESSING 待人工/重启处理
            log.error("failed to persist FAILED status taskId={} failCode={}", taskId, failCode, e);
        }
    }
}

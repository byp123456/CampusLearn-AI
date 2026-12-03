package com.campuslearn.ai.rag.ingest;

import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.config.AiProperties;
import com.campuslearn.ai.rag.ingest.api.dto.ChunkStrategyRequest;
import com.campuslearn.ai.rag.ingest.api.dto.RagIngestAcceptedResponse;
import com.campuslearn.ai.rag.ingest.api.dto.RagIngestRequest;
import com.campuslearn.ai.rag.ingest.api.dto.RagIngestTaskStatusResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.regex.Pattern;

/**
 * RAG 入库应用服务（契约 {@code Implements.md} v1.4 §11.4/§11.5）。
 *
 * <p>同步入口只做参数/切分策略解析、幂等登记与异步提交（不阻塞业务侧 5s read 超时）；
 * 解析/切分/embedding/写 pgvector 由 {@link RagIngestExecutor} 后台执行，终态经任务查询接口返回。
 */
@Slf4j
@Service
public class RagIngestService {

    private static final Pattern TASK_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{1,40}$");
    private static final int MIN_CHUNK_SIZE = 100;
    private static final int MAX_CHUNK_SIZE = 2000;
    private static final int MIN_CHUNK_OVERLAP = 0;
    private static final int MAX_CHUNK_OVERLAP = 500;

    private final RagIngestRegistrar registrar;
    private final RagIngestRepository repository;
    private final RagIngestExecutor executor;
    private final AiProperties aiProperties;

    public RagIngestService(RagIngestRegistrar registrar,
                            RagIngestRepository repository,
                            RagIngestExecutor executor,
                            AiProperties aiProperties) {
        this.registrar = registrar;
        this.repository = repository;
        this.executor = executor;
        this.aiProperties = aiProperties;
    }

    /**
     * 登记入库任务：异步返回 taskId/status（契约 §11.4）。
     */
    public RagIngestAcceptedResponse ingest(RagIngestRequest request) {
        ChunkStrategy strategy = resolveChunkStrategy(request.chunkStrategy());
        RagIngestRegistrar.RegistrationResult result =
                registrar.register(request, strategy.size(), strategy.overlap());
        if (result.scheduleExecution()) {
            // 登记事务已在 registrar 代理边界提交，此处才提交异步执行（跨 IO 操作不入事务）
            executor.schedule(result.taskId());
        }
        return new RagIngestAcceptedResponse(result.taskId(), result.status().name());
    }

    /**
     * 查询任务状态（只读幂等，契约 §11.5）。
     */
    public RagIngestTaskStatusResponse getTaskStatus(String taskId) {
        if (taskId == null || !TASK_ID_PATTERN.matcher(taskId).matches()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "taskId 格式非法");
        }
        IngestTask task = repository.findTask(taskId)
                .orElseThrow(() -> new BizException(ErrorCode.RESOURCE_NOT_FOUND, "入库任务不存在"));
        return RagIngestTaskStatusResponse.from(task);
    }

    /**
     * 解析有效切分参数：请求缺省字段回退 {@code app.ai.chunk.size/overlap}（800/100），
     * 跨字段 {@code overlap < size} 与区间校验失败 → 1001。
     */
    ChunkStrategy resolveChunkStrategy(ChunkStrategyRequest request) {
        int size = request != null && request.size() != null
                ? request.size()
                : aiProperties.getChunk().getSize();
        int overlap = request != null && request.overlap() != null
                ? request.overlap()
                : aiProperties.getChunk().getOverlap();
        if (size < MIN_CHUNK_SIZE || size > MAX_CHUNK_SIZE) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "chunkStrategy.size 必须在 " + MIN_CHUNK_SIZE + "–" + MAX_CHUNK_SIZE + " 之间");
        }
        if (overlap < MIN_CHUNK_OVERLAP || overlap > MAX_CHUNK_OVERLAP || overlap >= size) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "chunkStrategy.overlap 必须在 " + MIN_CHUNK_OVERLAP + "–" + MAX_CHUNK_OVERLAP
                            + " 之间且小于 size");
        }
        return new ChunkStrategy(size, overlap);
    }

    record ChunkStrategy(int size, int overlap) {
    }
}

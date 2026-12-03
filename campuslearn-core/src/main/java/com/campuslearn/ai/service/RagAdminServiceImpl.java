package com.campuslearn.ai.service;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.dto.RagIngestCommand;
import com.campuslearn.ai.dto.RagIngestResult;
import com.campuslearn.ai.dto.RagIngestTask;
import com.campuslearn.ai.dto.RagIngestRequest;
import com.campuslearn.ai.dto.RagSearchCommand;
import com.campuslearn.ai.dto.RagSearchRequest;
import com.campuslearn.ai.dto.RagSearchResult;
import com.campuslearn.ai.vo.RagDocumentDeleteVO;
import com.campuslearn.ai.vo.RagDocumentVO;
import com.campuslearn.ai.vo.RagIngestTaskVO;
import com.campuslearn.ai.vo.RagIngestVO;
import com.campuslearn.ai.vo.RagSearchResponseVO;
import com.campuslearn.ai.sync.RagSyncDispatcher;
import com.campuslearn.common.api.PageGuard;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.common.enums.RagDocumentStatus;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.file.entity.FileRecord;
import com.campuslearn.common.file.service.FileService;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.common.tx.AfterCommitRunner;
import com.campuslearn.course.api.RagCourseDocumentApi;
import com.campuslearn.course.api.RagCourseInfo;
import com.campuslearn.course.api.RagDocumentView;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * RAG 管理应用服务实现（M2 T2.11，{@code Implements.md} v1.4 §8.1–§8.5）。
 *
 * <p>事务与远程调用边界（AGENTS §5.1 / RED-07）：
 * <ul>
 *   <li>入库：事务内先落业务 {@code course_documents}（PENDING）→ 事务提交后调用内部
 *       {@code /internal/v1/rag/ingest} → 回写 PROCESSING/FAILED；失败不产生 chunk/向量半数据，
 *       业务元数据保留 FAILED 可重试（同 documentId+hash 幂等由内部保证）；</li>
 *   <li>删除：事务内软删业务文档 → 提交后<b>异步</b>触发内部删除（幂等，有界线程池 + 单次调用超时，
 *       G5 MAJ-03）；异步失败/超时仅 warn（不阻塞主业务），重复调用同一 DELETE 可再次触发内部清理；</li>
 *   <li>查询/检索：只读转发，不落事务。</li>
 * </ul>
 *
 * <p>权限（§15）：入库/任务/列表/删除 = TEACHER（仅本人课程）/OPERATOR/ADMIN；
 * 检索调试 = OPERATOR/ADMIN。
 */
@Slf4j
@Service
public class RagAdminServiceImpl implements RagAdminService {

    /** 内部任务 ID 形如 {@code rag-<32 hex>}；与 §11.5 的 ≤40 约束一致。 */
    private static final Pattern TASK_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{1,40}$");
    private static final int DEFAULT_PAGE = 1;
    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int DEFAULT_CHUNK_SIZE = 800;
    private static final int DEFAULT_CHUNK_OVERLAP = 100;

    private final InternalAiClient internalAiClient;
    private final RagCourseDocumentApi ragCourseDocumentApi;
    private final FileService fileService;
    private final RagSyncDispatcher ragSyncDispatcher;

    public RagAdminServiceImpl(InternalAiClient internalAiClient,
                               RagCourseDocumentApi ragCourseDocumentApi,
                               FileService fileService,
                               RagSyncDispatcher ragSyncDispatcher) {
        this.internalAiClient = internalAiClient;
        this.ragCourseDocumentApi = ragCourseDocumentApi;
        this.fileService = fileService;
        this.ragSyncDispatcher = ragSyncDispatcher;
    }

    @Override
    public RagIngestVO ingest(RagIngestRequest request) {
        UserPrincipal user = requireManager();
        validateChunkStrategy(request.chunkStrategy());
        RagCourseInfo course = ragCourseDocumentApi.requireCourse(request.courseId());
        assertCourseManageable(course, user);
        FileRecord file = fileService.findByUrl(request.fileUrl());
        if (file == null) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "文件不存在，请先上传文件（bizType=COURSE_DOC）");
        }
        if (!FileService.BIZ_COURSE_DOC.equals(file.getBizType())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "文件不是课程文档类型（bizType 必须为 COURSE_DOC）");
        }
        if (user.role() == Role.TEACHER && !Objects.equals(file.getUploaderId(), user.userId())) {
            throw new BizException(ErrorCode.FORBIDDEN, "只能引用本人上传的课程文档");
        }

        // 事务内先落业务元数据（PENDING），拿到业务 documentId 作为内部入库幂等键的一半
        RagDocumentView document = ragCourseDocumentApi.prepareIngest(
                request.courseId(), file.getId(), user.userId(), request.documentName().trim(),
                request.fileType(), request.contentHash());

        // 事务外调用内部入库（异步登记，不做解析/embedding 长任务）
        RagIngestResult result;
        try {
            result = internalAiClient.ragIngest(new RagIngestCommand(
                    document.documentId(), file.getId(), request.courseId(), document.title(),
                    request.fileUrl().trim(), request.contentHash(), request.fileType(),
                    chunkStrategyCommand(request.chunkStrategy())));
        } catch (RuntimeException e) {
            markIngestFailedBestEffort(document.documentId());
            log.warn("rag ingest forward failed documentId={} courseId={} traceId={} error={}",
                    document.documentId(), request.courseId(), com.campuslearn.common.trace.TraceContext.currentTraceId(),
                    e.getClass().getSimpleName());
            throw AiForwardErrors.map(e);
        }
        ragCourseDocumentApi.markIngestStarted(document.documentId(), result.taskId());
        log.info("rag ingest accepted documentId={} courseId={} taskId={} status={} traceId={}",
                document.documentId(), request.courseId(), result.taskId(), result.status(),
                com.campuslearn.common.trace.TraceContext.currentTraceId());
        return new RagIngestVO(document.documentId(), result.taskId(), result.status());
    }

    @Override
    public RagIngestTaskVO taskStatus(String taskId) {
        UserPrincipal user = requireManager();
        if (taskId == null || !TASK_ID_PATTERN.matcher(taskId).matches()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "taskId 格式非法");
        }
        RagIngestTask task;
        try {
            task = internalAiClient.ragIngestStatus(taskId);
        } catch (RuntimeException e) {
            throw AiForwardErrors.map(e);
        }
        Long courseId = null;
        Optional<RagDocumentView> document = ragCourseDocumentApi.find(task.documentId());
        if (document.isEmpty()) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "入库任务关联的课程文档不存在");
        }
        courseId = document.get().courseId();
        assertCourseManageable(ragCourseDocumentApi.requireCourse(courseId), user);
        updateIngestStatusBestEffort(document.get().documentId(), task.status(), task.taskId());
        return new RagIngestTaskVO(task.taskId(), task.documentId(), courseId, task.status(),
                task.failCode(), task.retryable(), task.chunkCount(), task.version(), task.updatedAt());
    }

    @Override
    public PageResult<RagDocumentVO> listDocuments(Long courseId, String status, int page, int pageSize) {
        UserPrincipal user = requireManager();
        PageGuard.validate(page, pageSize);
        if (status != null && !status.isBlank() && RagDocumentStatus.parse(status) == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "status 非法：" + status);
        }
        Long teacherScope = null;
        if (courseId != null) {
            assertCourseManageable(ragCourseDocumentApi.requireCourse(courseId), user);
        } else if (user.role() == Role.TEACHER) {
            teacherScope = user.userId();
        }
        PageResult<RagDocumentView> result = ragCourseDocumentApi.page(
                courseId, status, teacherScope, page, pageSize);
        List<RagDocumentVO> records = result.records().stream().map(this::toDocumentVO).toList();
        return new PageResult<>(records, result.page(), result.pageSize(), result.total(), result.totalPages());
    }

    @Override
    public RagDocumentDeleteVO deleteDocument(long documentId) {
        UserPrincipal user = requireManager();
        if (documentId <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "documentId 必须为正整数");
        }
        Optional<RagDocumentView> existing = ragCourseDocumentApi.find(documentId);
        if (existing.isEmpty()) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "课程文档不存在");
        }
        assertCourseManageable(ragCourseDocumentApi.requireCourse(existing.get().courseId()), user);
        // 软删业务文档（事务提交后异步触发内部软删/删向量，G5 MAJ-03：不阻塞删除接口）
        String traceId = com.campuslearn.common.trace.TraceContext.currentTraceId();
        RagDocumentView deleted = ragCourseDocumentApi.softDelete(documentId);
        AfterCommitRunner.run(() -> ragSyncDispatcher.submitDocumentDelete(documentId, traceId));
        log.info("rag document deleted documentId={} courseId={} traceId={}", documentId, deleted.courseId(),
                com.campuslearn.common.trace.TraceContext.currentTraceId());
        return new RagDocumentDeleteVO(documentId, true);
    }

    @Override
    public RagSearchResponseVO search(RagSearchRequest request) {
        UserPrincipal user = CurrentUser.get();
        if (user.role() != Role.OPERATOR && user.role() != Role.ADMIN) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅 OPERATOR/ADMIN 可调用检索调试接口");
        }
        RagSearchResult result;
        try {
            result = internalAiClient.ragSearch(new RagSearchCommand(
                    request.courseId(), request.query().trim(), request.topK(), request.efSearch(), true));
        } catch (RuntimeException e) {
            throw AiForwardErrors.map(e);
        }
        List<RagSearchResponseVO.Chunk> chunks = result.chunks() == null ? List.of()
                : result.chunks().stream()
                        .map(chunk -> new RagSearchResponseVO.Chunk(chunk.chunkId(), chunk.documentId(),
                                chunk.courseId(), chunk.title(), chunk.chunkNo(), chunk.content(),
                                chunk.similarity()))
                        .toList();
        return new RagSearchResponseVO(request.courseId(), true, chunks);
    }

    // ------------------------------------------------------------------ helpers

    private void markIngestFailedBestEffort(long documentId) {
        try {
            ragCourseDocumentApi.markIngestFailed(documentId);
        } catch (RuntimeException e) {
            log.warn("rag document mark FAILED failed documentId={} error={}",
                    documentId, e.getClass().getSimpleName());
        }
    }

    private void updateIngestStatusBestEffort(long documentId, String status, String taskId) {
        try {
            ragCourseDocumentApi.updateIngestStatus(documentId, status, taskId);
        } catch (RuntimeException e) {
            log.warn("rag document status backfill failed documentId={} status={} error={}",
                    documentId, status, e.getClass().getSimpleName());
        }
    }

    private UserPrincipal requireManager() {
        UserPrincipal user = CurrentUser.get();
        if (user.role() != Role.TEACHER && user.role() != Role.OPERATOR && user.role() != Role.ADMIN) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        return user;
    }

    private void assertCourseManageable(RagCourseInfo course, UserPrincipal user) {
        if (user.role() == Role.TEACHER && course.teacherId() != user.userId()) {
            throw new BizException(ErrorCode.FORBIDDEN, "只能管理本人课程的 RAG 文档");
        }
    }

    /** 切分参数跨字段校验：有效 overlap 必须 &lt; 有效 size（缺省 800/100，§11.4）。 */
    private void validateChunkStrategy(RagIngestRequest.ChunkStrategy strategy) {
        if (strategy == null) {
            return;
        }
        int size = strategy.size() == null ? DEFAULT_CHUNK_SIZE : strategy.size();
        int overlap = strategy.overlap() == null ? DEFAULT_CHUNK_OVERLAP : strategy.overlap();
        if (overlap >= size) {
            throw new BizException(ErrorCode.PARAM_INVALID, "chunkStrategy.overlap 必须小于 size");
        }
    }

    private RagIngestCommand.ChunkStrategy chunkStrategyCommand(RagIngestRequest.ChunkStrategy strategy) {
        return strategy == null ? null
                : new RagIngestCommand.ChunkStrategy(strategy.size(), strategy.overlap());
    }

    private RagDocumentVO toDocumentVO(RagDocumentView view) {
        return new RagDocumentVO(view.documentId(), view.courseId(), view.title(), view.fileType(),
                view.freePreview(), view.status(), view.ingestTaskId(), view.contentHash(), view.url(),
                iso(view.createdAt()), iso(view.updatedAt()));
    }

    private String iso(OffsetDateTime time) {
        return time == null ? null : time.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }
}

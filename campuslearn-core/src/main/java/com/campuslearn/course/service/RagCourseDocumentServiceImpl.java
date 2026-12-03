package com.campuslearn.course.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campuslearn.common.api.PageGuard;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.common.enums.RagDocumentStatus;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.file.entity.FileRecord;
import com.campuslearn.common.file.mapper.FileRecordMapper;
import com.campuslearn.course.api.RagCourseDocumentApi;
import com.campuslearn.course.api.RagCourseInfo;
import com.campuslearn.course.api.RagDocumentView;
import com.campuslearn.course.entity.Course;
import com.campuslearn.course.entity.CourseDocument;
import com.campuslearn.course.mapper.CourseDocumentMapper;
import com.campuslearn.course.mapper.CourseMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 课程文档 RAG 管理跨模块 API 实现（M2 T2.11）。
 *
 * <p>职责：业务库 {@code course_documents} 的 RAG 元数据读写 + 软删 + 分页；不调用 ai-service
 * （远程调用由 ai 适配层在事务提交后编排）。事务边界：写方法 {@code @Transactional}。
 */
@Service
public class RagCourseDocumentServiceImpl implements RagCourseDocumentApi {

    /** 教师跨课程文档列表时课程 ID 提取上限（教师课程数有界，防误配置全表）。 */
    private static final int MAX_TEACHER_COURSES = 500;

    private static final ZoneId SERVER_ZONE = ZoneId.of("Asia/Shanghai");

    private final CourseMapper courseMapper;
    private final CourseDocumentMapper documentMapper;
    private final FileRecordMapper fileRecordMapper;

    public RagCourseDocumentServiceImpl(CourseMapper courseMapper, CourseDocumentMapper documentMapper,
                                        FileRecordMapper fileRecordMapper) {
        this.courseMapper = courseMapper;
        this.documentMapper = documentMapper;
        this.fileRecordMapper = fileRecordMapper;
    }

    @Override
    public RagCourseInfo requireCourse(long courseId) {
        if (courseId <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "courseId 必须为正整数");
        }
        Course course = courseMapper.selectById(courseId);
        if (course == null) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "课程不存在");
        }
        return new RagCourseInfo(courseId, course.getTitle(),
                course.getTeacherId() == null ? 0L : course.getTeacherId());
    }

    @Override
    public Optional<RagDocumentView> find(long documentId) {
        CourseDocument document = documentMapper.selectById(documentId);
        if (document == null) {
            return Optional.empty();
        }
        return Optional.of(toView(document, findFile(document.getFileId())));
    }

    @Override
    @Transactional
    public RagDocumentView prepareIngest(long courseId, long fileId, long uploaderId,
                                         String title, String fileType, String contentHash) {
        // 先找未软删行：存在则幂等复用（§11.4 documentId 幂等键）
        CourseDocument active = findActiveByCourseAndFile(courseId, fileId);
        if (active != null) {
            return toView(resetToPending(active, title, fileType, contentHash), findFile(fileId));
        }
        // 不存在未软删行（可能是首次入库，或历史行已 DELETED）：新增业务文档（新 documentId）。
        // G5 MAJ-02：软删行的 documentId 在 ai-service 已存在 DELETED 版本，内部入库会以 3001 拒绝登记，
        // 因此不得“复活”旧行复用 documentId；旧 DELETED 行保持不变供审计/向量清理追溯。
        return toView(insertPending(courseId, fileId, uploaderId, title, fileType, contentHash),
                findFile(fileId));
    }

    @Override
    @Transactional
    public void markIngestStarted(long documentId, String ingestTaskId) {
        updateState(documentId, RagDocumentStatus.PROCESSING, ingestTaskId);
    }

    @Override
    @Transactional
    public void markIngestFailed(long documentId) {
        updateState(documentId, RagDocumentStatus.FAILED, null);
    }

    @Override
    @Transactional
    public void updateIngestStatus(long documentId, String status, String ingestTaskId) {
        RagDocumentStatus parsed = RagDocumentStatus.parse(status);
        if (parsed == null) {
            return;
        }
        updateState(documentId, parsed, ingestTaskId);
    }

    @Override
    @Transactional
    public RagDocumentView softDelete(long documentId) {
        CourseDocument document = documentMapper.selectById(documentId);
        if (document == null) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "课程文档不存在");
        }
        FileRecord file = findFile(document.getFileId());
        if (Boolean.TRUE.equals(document.getDeleted())) {
            return toView(document, file);
        }
        LocalDateTime now = LocalDateTime.now(SERVER_ZONE);
        documentMapper.update(null, new LambdaUpdateWrapper<CourseDocument>()
                .eq(CourseDocument::getId, documentId)
                .set(CourseDocument::getDeleted, true)
                .set(CourseDocument::getDeletedAt, now)
                .set(CourseDocument::getRagStatus, RagDocumentStatus.DELETED)
                .set(CourseDocument::getUpdatedAt, now));
        document.setDeleted(true);
        document.setDeletedAt(now);
        document.setRagStatus(RagDocumentStatus.DELETED);
        document.setUpdatedAt(now);
        return toView(document, file);
    }

    @Override
    public PageResult<RagDocumentView> page(Long courseId, String status, Long teacherId,
                                            int page, int pageSize) {
        PageGuard.validate(page, pageSize);
        LambdaQueryWrapper<CourseDocument> wrapper = new LambdaQueryWrapper<CourseDocument>()
                .eq(CourseDocument::getDeleted, false);
        if (courseId != null) {
            wrapper.eq(CourseDocument::getCourseId, courseId);
        }
        if (status != null && !status.isBlank()) {
            RagDocumentStatus parsed = RagDocumentStatus.parse(status);
            if (parsed == null) {
                throw new BizException(ErrorCode.PARAM_INVALID, "status 非法：" + status);
            }
            wrapper.eq(CourseDocument::getRagStatus, parsed);
        }
        if (teacherId != null) {
            List<Long> ownedCourseIds = ownedCourseIds(teacherId);
            if (ownedCourseIds.isEmpty()) {
                return new PageResult<>(List.of(), page, pageSize, 0, 0);
            }
            wrapper.in(CourseDocument::getCourseId, ownedCourseIds);
        }
        wrapper.orderByDesc(CourseDocument::getId);
        Page<CourseDocument> result = documentMapper.selectPage(new Page<>(page, pageSize), wrapper);
        Map<Long, FileRecord> files = batchFiles(result.getRecords());
        return PageResult.from(result, document -> toView(document,
                document.getFileId() == null ? null : files.get(document.getFileId())));
    }

    // ------------------------------------------------------------------ helpers

    private void updateState(long documentId, RagDocumentStatus status, String ingestTaskId) {
        documentMapper.update(null, new LambdaUpdateWrapper<CourseDocument>()
                .eq(CourseDocument::getId, documentId)
                .set(CourseDocument::getRagStatus, status)
                .set(CourseDocument::getIngestTaskId, ingestTaskId)
                .set(CourseDocument::getUpdatedAt, LocalDateTime.now(SERVER_ZONE)));
    }

    /** 新增待入库业务文档（未软删）；V11 唯一索引只约束未删行，软删历史行可与新行共存。 */
    private CourseDocument insertPending(long courseId, long fileId, long uploaderId,
                                         String title, String fileType, String contentHash) {
        CourseDocument document = newPending(courseId, fileId, uploaderId, title, fileType, contentHash);
        try {
            documentMapper.insert(document);
            return document;
        } catch (DuplicateKeyException e) {
            // 并发首次入库：唯一约束收敛后回查未删行并幂等复用，不产生第二条未删文档
            CourseDocument active = findActiveByCourseAndFile(courseId, fileId);
            if (active == null) {
                throw e;
            }
            return resetToPending(active, title, fileType, contentHash);
        }
    }

    private CourseDocument newPending(long courseId, long fileId, long uploaderId,
                                      String title, String fileType, String contentHash) {
        CourseDocument document = new CourseDocument();
        document.setCourseId(courseId);
        document.setFileId(fileId);
        document.setTitle(title);
        document.setSortOrder(0);
        document.setFreePreview(false);
        document.setUploaderId(uploaderId);
        document.setFileType(fileType);
        document.setContentHash(contentHash);
        document.setIngestTaskId(null);
        document.setRagStatus(RagDocumentStatus.PENDING);
        document.setDeleted(false);
        document.setDeletedAt(null);
        return document;
    }

    /** 复用未软删行：更新 RAG 元数据并复位为 PENDING（重复入库幂等）。 */
    private CourseDocument resetToPending(CourseDocument document, String title, String fileType,
                                          String contentHash) {
        LocalDateTime now = LocalDateTime.now(SERVER_ZONE);
        documentMapper.update(null, new LambdaUpdateWrapper<CourseDocument>()
                .eq(CourseDocument::getId, document.getId())
                .eq(CourseDocument::getDeleted, false)
                .set(CourseDocument::getTitle, title)
                .set(CourseDocument::getFileType, fileType)
                .set(CourseDocument::getContentHash, contentHash)
                .set(CourseDocument::getIngestTaskId, null)
                .set(CourseDocument::getRagStatus, RagDocumentStatus.PENDING)
                .set(CourseDocument::getUpdatedAt, now));
        document.setTitle(title);
        document.setFileType(fileType);
        document.setContentHash(contentHash);
        document.setIngestTaskId(null);
        document.setRagStatus(RagDocumentStatus.PENDING);
        document.setUpdatedAt(now);
        return document;
    }

    /**
     * 按课程+文件查未软删行（V11 前返回唯一行，V11 后即“当前有效文档”）。
     *
     * <p>查询可用 V11 的 {@code idx_course_docs_course_file(course_id, file_id)} 定位；
     * {@code ORDER BY id DESC} 在同课程+文件内可直接反向扫描索引，避免 filesort。
     */
    private CourseDocument findActiveByCourseAndFile(long courseId, long fileId) {
        return documentMapper.selectOne(new LambdaQueryWrapper<CourseDocument>()
                .eq(CourseDocument::getCourseId, courseId)
                .eq(CourseDocument::getFileId, fileId)
                .eq(CourseDocument::getDeleted, false)
                .orderByDesc(CourseDocument::getId)
                .last("LIMIT 1"));
    }

    private List<Long> ownedCourseIds(long teacherId) {
        return courseMapper.selectList(new LambdaQueryWrapper<Course>()
                        .select(Course::getId)
                        .eq(Course::getTeacherId, teacherId)
                        .last("LIMIT " + MAX_TEACHER_COURSES))
                .stream().map(Course::getId).toList();
    }

    private FileRecord findFile(Long fileId) {
        return fileId == null ? null : fileRecordMapper.selectById(fileId);
    }

    private Map<Long, FileRecord> batchFiles(List<CourseDocument> documents) {
        List<Long> fileIds = documents.stream().map(CourseDocument::getFileId)
                .filter(java.util.Objects::nonNull).distinct().toList();
        if (fileIds.isEmpty()) {
            return Map.of();
        }
        return fileRecordMapper.selectBatchIds(fileIds).stream()
                .collect(Collectors.toMap(FileRecord::getId, Function.identity()));
    }

    private RagDocumentView toView(CourseDocument document, FileRecord file) {
        return new RagDocumentView(
                document.getId(),
                document.getCourseId() == null ? 0L : document.getCourseId(),
                document.getFileId() == null ? 0L : document.getFileId(),
                document.getTitle(),
                file == null ? null : file.getUrl(),
                resolveFileType(document, file),
                document.getContentHash(),
                document.getIngestTaskId(),
                document.getRagStatus() == null ? RagDocumentStatus.NOT_INGESTED.name()
                        : document.getRagStatus().name(),
                Boolean.TRUE.equals(document.getFreePreview()),
                document.getSortOrder() == null ? 0 : document.getSortOrder(),
                toOffset(document.getCreatedAt()),
                toOffset(document.getUpdatedAt()));
    }

    /** RAG 显式 fileType 优先；M1.6 存量文档按原文件扩展名推导（未知为 null）。 */
    private String resolveFileType(CourseDocument document, FileRecord file) {
        if (document.getFileType() != null && !document.getFileType().isBlank()) {
            return document.getFileType();
        }
        if (file == null || file.getOriginalName() == null) {
            return null;
        }
        int dot = file.getOriginalName().lastIndexOf('.');
        if (dot < 0 || dot == file.getOriginalName().length() - 1) {
            return null;
        }
        return switch (file.getOriginalName().substring(dot + 1).toLowerCase(java.util.Locale.ROOT)) {
            case "pdf" -> "PDF";
            case "md", "markdown" -> "MARKDOWN";
            case "docx" -> "DOCX";
            case "pptx" -> "PPTX";
            case "txt" -> "TXT";
            default -> null;
        };
    }

    private OffsetDateTime toOffset(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.atZone(SERVER_ZONE).toOffsetDateTime();
    }
}

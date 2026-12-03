package com.campuslearn.course.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.file.entity.FileRecord;
import com.campuslearn.common.file.mapper.FileRecordMapper;
import com.campuslearn.common.file.service.FileService;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.course.api.CourseDocumentDeletedEvent;
import com.campuslearn.course.dto.AddCourseDocumentRequest;
import com.campuslearn.course.entity.Course;
import com.campuslearn.course.entity.CourseDocument;
import com.campuslearn.course.mapper.CourseDocumentMapper;
import com.campuslearn.course.vo.CourseDocumentVO;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 课程预览文档服务：教师（本人课程）/运营/管理员可上传，学生可查看上架课程的文档。
 */
@Service
public class CourseDocumentService {

    private final CourseDocumentMapper documentMapper;
    private final CourseQueryService courseQueryService;
    private final FileService fileService;
    private final FileRecordMapper fileRecordMapper;
    private final ApplicationEventPublisher eventPublisher;

    public CourseDocumentService(CourseDocumentMapper documentMapper, CourseQueryService courseQueryService,
                                 FileService fileService, FileRecordMapper fileRecordMapper,
                                 ApplicationEventPublisher eventPublisher) {
        this.documentMapper = documentMapper;
        this.courseQueryService = courseQueryService;
        this.fileService = fileService;
        this.fileRecordMapper = fileRecordMapper;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public CourseDocumentVO add(long courseId, AddCourseDocumentRequest request) {
        UserPrincipal user = CurrentUser.get();
        if (user.role() != Role.TEACHER && user.role() != Role.OPERATOR && user.role() != Role.ADMIN) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        Course course = courseQueryService.requireCourse(courseId);
        if (user.role() == Role.TEACHER && !Objects.equals(course.getTeacherId(), user.userId())) {
            throw new BizException(ErrorCode.FORBIDDEN, "只能管理本人课程的文档");
        }
        FileRecord file = fileService.requireFile(request.fileId());
        if (!FileService.BIZ_COURSE_DOC.equals(file.getBizType())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "文件不是课程文档类型");
        }
        if (user.role() == Role.TEACHER && !Objects.equals(file.getUploaderId(), user.userId())) {
            throw new BizException(ErrorCode.FORBIDDEN, "只能引用本人上传的文档");
        }
        CourseDocument document = new CourseDocument();
        document.setCourseId(courseId);
        document.setFileId(file.getId());
        document.setTitle(request.title());
        document.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        document.setFreePreview(Boolean.TRUE.equals(request.freePreview()));
        document.setUploaderId(user.userId());
        try {
            documentMapper.insert(document);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.DUPLICATE_REQUEST, "该文档已添加到课程");
        }
        return toVO(document, file);
    }

    public List<CourseDocumentVO> list(long courseId) {
        // 复用课程可见性：未上架课程对游客 3002，本人教师/管理员可见
        courseQueryService.detail(courseId);
        boolean manager = canManageDocuments(courseId);
        LambdaQueryWrapper<CourseDocument> wrapper = new LambdaQueryWrapper<CourseDocument>()
                .eq(CourseDocument::getCourseId, courseId)
                // M2 T2.11：软删的 RAG 管理文档不得再出现在公开预览列表
                .eq(CourseDocument::getDeleted, false)
                .orderByAsc(CourseDocument::getSortOrder)
                .orderByAsc(CourseDocument::getId)
                .last("LIMIT 100");
        if (!manager) {
            // 免费试看语义：游客/未开通学生仅能看到 freePreview 文档，全量文档走学习模块权益校验接口
            wrapper.eq(CourseDocument::getFreePreview, true);
        }
        List<CourseDocument> documents = documentMapper.selectList(wrapper);
        if (documents.isEmpty()) {
            return List.of();
        }
        Map<Long, FileRecord> files = fileRecordMapper.selectBatchIds(
                        documents.stream().map(CourseDocument::getFileId).toList())
                .stream().collect(Collectors.toMap(FileRecord::getId, Function.identity()));
        return documents.stream()
                .filter(document -> files.containsKey(document.getFileId()))
                .map(document -> toVO(document, files.get(document.getFileId())))
                .toList();
    }

    @Transactional
    public void delete(long courseId, long documentId) {
        UserPrincipal user = CurrentUser.get();
        CourseDocument document = documentMapper.selectById(documentId);
        if (document == null || !Objects.equals(document.getCourseId(), courseId)) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "课程文档不存在");
        }
        Course course = courseQueryService.requireCourse(courseId);
        boolean admin = user.role() == Role.ADMIN || user.role() == Role.OPERATOR;
        boolean ownerTeacher = user.role() == Role.TEACHER && Objects.equals(course.getTeacherId(), user.userId());
        if (!admin && !ownerTeacher) {
            throw new BizException(ErrorCode.FORBIDDEN, "只能删除本人课程的文档");
        }
        documentMapper.deleteById(documentId);
        // M2 T2.11：删除事务提交后同步 ai-service 软删 RAG 文档 + 删向量（§11.7.1，T+1min SLO）。
        // 事件在事务内发布、ai 侧 AFTER_COMMIT 消费；失败只 warn，不阻塞主业务。
        eventPublisher.publishEvent(new CourseDocumentDeletedEvent(courseId, documentId));
    }

    private boolean canManageDocuments(long courseId) {
        var current = CurrentUser.optional();
        if (current.isEmpty()) {
            return false;
        }
        UserPrincipal user = current.get();
        if (user.role() == Role.ADMIN || user.role() == Role.OPERATOR) {
            return true;
        }
        if (user.role() == Role.TEACHER) {
            Course course = courseQueryService.requireCourse(courseId);
            return Objects.equals(course.getTeacherId(), user.userId());
        }
        return false;
    }

    private CourseDocumentVO toVO(CourseDocument document, FileRecord file) {
        return new CourseDocumentVO(document.getId(), file.getId(), document.getTitle(), file.getUrl(),
                file.getContentType(), file.getSizeBytes(),
                document.getSortOrder() == null ? 0 : document.getSortOrder(),
                Boolean.TRUE.equals(document.getFreePreview()));
    }
}



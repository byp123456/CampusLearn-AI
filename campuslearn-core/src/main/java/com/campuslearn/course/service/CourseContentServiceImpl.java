package com.campuslearn.course.service;

import com.campuslearn.course.api.CourseContentApi;
import com.campuslearn.course.api.CourseDocumentInfo;
import com.campuslearn.course.entity.CourseDocument;
import com.campuslearn.course.mapper.CourseDocumentMapper;
import com.campuslearn.common.file.entity.FileRecord;
import com.campuslearn.common.file.mapper.FileRecordMapper;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 课程内容只读实现（文档 + 文件元数据），供学习模块在权益校验后读取全部文档。
 *
 * <p>MIN-06：与公开列表 §4.6.2 对齐，单课程文档上限 100（LIMIT 100）。
 */
@Service
public class CourseContentServiceImpl implements CourseContentApi {

    /** 与 Implements.md §4.6.2 的公开文档列表上限一致（MIN-06）。 */
    private static final int DOCUMENT_LIMIT = 100;

    private final CourseDocumentMapper courseDocumentMapper;
    private final FileRecordMapper fileRecordMapper;

    public CourseContentServiceImpl(CourseDocumentMapper courseDocumentMapper, FileRecordMapper fileRecordMapper) {
        this.courseDocumentMapper = courseDocumentMapper;
        this.fileRecordMapper = fileRecordMapper;
    }

    @Override
    public List<CourseDocumentInfo> documents(long courseId) {
        List<CourseDocument> documents = courseDocumentMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<CourseDocument>()
                        .eq(CourseDocument::getCourseId, courseId)
                        // M2 T2.11：软删的 RAG 管理文档对学习模块不可见
                        .eq(CourseDocument::getDeleted, false)
                        .orderByAsc(CourseDocument::getSortOrder)
                        .orderByAsc(CourseDocument::getId)
                        .last("LIMIT " + DOCUMENT_LIMIT));
        if (documents.isEmpty()) {
            return List.of();
        }
        Map<Long, FileRecord> files = fileRecordMapper.selectBatchIds(
                        documents.stream().map(CourseDocument::getFileId).toList())
                .stream().collect(Collectors.toMap(FileRecord::getId, Function.identity()));
        return documents.stream()
                .filter(document -> files.containsKey(document.getFileId()))
                .map(document -> {
                    FileRecord file = files.get(document.getFileId());
                    return new CourseDocumentInfo(document.getId(), file.getId(), document.getTitle(),
                            file.getUrl(), file.getContentType(),
                            file.getSizeBytes() == null ? 0L : file.getSizeBytes(),
                            document.getSortOrder() == null ? 0 : document.getSortOrder(),
                            Boolean.TRUE.equals(document.getFreePreview()));
                })
                .toList();
    }
}

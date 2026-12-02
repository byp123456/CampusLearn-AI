package com.campuslearn.course.service;

import com.campuslearn.common.file.entity.FileRecord;
import com.campuslearn.common.file.mapper.FileRecordMapper;
import com.campuslearn.course.api.CourseDocumentInfo;
import com.campuslearn.course.entity.CourseDocument;
import com.campuslearn.course.mapper.CourseDocumentMapper;
import com.campuslearn.config.MybatisTestSupport;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 学习模块全量文档只读实现单元测试（BLK-05）：文档 + 文件元数据映射、缺失文件跳过、列表上限 100。
 */
@ExtendWith(MockitoExtension.class)
class CourseContentServiceImplTest {

    @Mock
    private CourseDocumentMapper courseDocumentMapper;
    @Mock
    private FileRecordMapper fileRecordMapper;

    private CourseContentServiceImpl service;

    @BeforeAll
    static void initMybatisLambdaCache() {
        MybatisTestSupport.initTableInfo(CourseDocument.class);
    }

    @BeforeEach
    void setUp() {
        service = new CourseContentServiceImpl(courseDocumentMapper, fileRecordMapper);
    }

    @Test
    void documentsShouldReturnMetadataAndLimitResults() {
        CourseDocument document = new CourseDocument();
        document.setId(7L);
        document.setCourseId(1L);
        document.setFileId(5L);
        document.setTitle("讲义");
        document.setSortOrder(1);
        document.setFreePreview(false);
        when(courseDocumentMapper.selectList(any())).thenReturn(List.of(document));
        FileRecord file = new FileRecord();
        file.setId(5L);
        file.setUrl("https://cdn/doc.pdf");
        file.setContentType("application/pdf");
        file.setSizeBytes(1024L);
        when(fileRecordMapper.selectBatchIds(any())).thenReturn(List.of(file));

        List<CourseDocumentInfo> result = service.documents(1L);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).url()).isEqualTo("https://cdn/doc.pdf");
        assertThat(result.get(0).freePreview()).isFalse();
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<CourseDocument>> captor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        verify(courseDocumentMapper).selectList(captor.capture());
        // MIN-06：与公开列表一致的上限 100
        assertThat(captor.getValue().getSqlSegment()).contains("LIMIT 100");
    }

    @Test
    void documentsShouldSkipRowsWhoseFileMissing() {
        CourseDocument document = new CourseDocument();
        document.setId(7L);
        document.setCourseId(1L);
        document.setFileId(5L);
        document.setTitle("讲义");
        when(courseDocumentMapper.selectList(any())).thenReturn(List.of(document));
        when(fileRecordMapper.selectBatchIds(any())).thenReturn(List.of());

        assertThat(service.documents(1L)).isEmpty();
    }

    @Test
    void documentsShouldReturnEmptyWithoutQueryingFiles() {
        when(courseDocumentMapper.selectList(any())).thenReturn(List.of());

        assertThat(service.documents(1L)).isEmpty();
    }
}

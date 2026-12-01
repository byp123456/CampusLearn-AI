package com.campuslearn.course.service;

import com.campuslearn.common.enums.CourseStatus;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.file.entity.FileRecord;
import com.campuslearn.common.file.mapper.FileRecordMapper;
import com.campuslearn.common.file.service.FileService;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.course.dto.AddCourseDocumentRequest;
import com.campuslearn.course.entity.Course;
import com.campuslearn.course.entity.CourseDocument;
import com.campuslearn.course.mapper.CourseDocumentMapper;
import com.campuslearn.course.vo.CourseDocumentVO;
import com.campuslearn.course.vo.CourseDetailVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseDocumentServiceTest {

    @Mock
    private CourseDocumentMapper documentMapper;
    @Mock
    private CourseQueryService courseQueryService;
    @Mock
    private FileService fileService;
    @Mock
    private FileRecordMapper fileRecordMapper;

    private CourseDocumentService service;

    @BeforeEach
    void setUp() {
        service = new CourseDocumentService(documentMapper, courseQueryService, fileService, fileRecordMapper);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void teacherCanAddDocumentToOwnCourse() {
        authenticate(10L, com.campuslearn.common.enums.Role.TEACHER);
        Course course = new Course();
        course.setId(1L);
        course.setTeacherId(10L);
        course.setStatus(CourseStatus.ON_SHELF);
        when(courseQueryService.requireCourse(1L)).thenReturn(course);
        when(fileService.requireFile(5L)).thenReturn(file(5L, 10L));
        when(documentMapper.insert(any(CourseDocument.class))).thenAnswer(invocation -> {
            invocation.<CourseDocument>getArgument(0).setId(7L);
            return 1;
        });

        CourseDocumentVO vo = service.add(1L, new AddCourseDocumentRequest(5L, "第一章讲义", 1));

        assertThat(vo.documentId()).isEqualTo(7L);
        assertThat(vo.url()).isEqualTo("https://cdn/doc.pdf");
        verify(documentMapper).insert(any(CourseDocument.class));
    }

    @Test
    void teacherCannotAddDocumentToOthersCourse() {
        authenticate(10L, com.campuslearn.common.enums.Role.TEACHER);
        Course course = new Course();
        course.setId(1L);
        course.setTeacherId(99L);
        course.setStatus(CourseStatus.ON_SHELF);
        when(courseQueryService.requireCourse(1L)).thenReturn(course);

        assertThatThrownBy(() -> service.add(1L, new AddCourseDocumentRequest(5L, "讲义", 0)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    }

    @Test
    void listShouldReturnDocumentsForVisibleCourse() {
        when(courseQueryService.detail(1L)).thenReturn(detail("ON_SHELF"));
        CourseDocument document = new CourseDocument();
        document.setId(3L);
        document.setCourseId(1L);
        document.setFileId(5L);
        document.setTitle("讲义");
        document.setSortOrder(1);
        when(documentMapper.selectList(any())).thenReturn(List.of(document));
        when(fileRecordMapper.selectBatchIds(any())).thenReturn(List.of(file(5L, 10L)));

        List<CourseDocumentVO> result = service.list(1L);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).title()).isEqualTo("讲义");
        assertThat(result.get(0).url()).isEqualTo("https://cdn/doc.pdf");
    }

    private FileRecord file(long id, long uploaderId) {
        FileRecord record = new FileRecord();
        record.setId(id);
        record.setUploaderId(uploaderId);
        record.setBizType(FileService.BIZ_COURSE_DOC);
        record.setUrl("https://cdn/doc.pdf");
        record.setContentType("application/pdf");
        record.setSizeBytes(100L);
        return record;
    }

    private CourseDetailVO detail(String status) {
        return new CourseDetailVO(1L, "t", null, null, 10L, "T", "cat", null, List.of(),
                "BEGINNER", 0, 0, status, 0, List.of(),
                OffsetDateTime.parse("2026-12-01T10:00:00+08:00"));
    }

    private void authenticate(long userId, com.campuslearn.common.enums.Role role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(userId, role), "token", List.of()));
    }
}


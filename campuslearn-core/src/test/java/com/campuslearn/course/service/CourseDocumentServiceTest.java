package com.campuslearn.course.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campuslearn.common.enums.CourseStatus;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.file.entity.FileRecord;
import com.campuslearn.common.file.mapper.FileRecordMapper;
import com.campuslearn.common.file.service.FileService;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.course.api.CourseDocumentDeletedEvent;
import com.campuslearn.course.dto.AddCourseDocumentRequest;
import com.campuslearn.course.entity.Course;
import com.campuslearn.course.entity.CourseDocument;
import com.campuslearn.course.mapper.CourseDocumentMapper;
import com.campuslearn.course.vo.CourseDetailVO;
import com.campuslearn.course.vo.CourseDocumentVO;
import org.junit.jupiter.api.AfterEach;
import com.campuslearn.config.MybatisTestSupport;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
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
    @Mock
    private ApplicationEventPublisher eventPublisher;

    private CourseDocumentService service;

    @BeforeAll
    static void initMybatisLambdaCache() {
        MybatisTestSupport.initTableInfo(CourseDocument.class);
    }

    @BeforeEach
    void setUp() {
        service = new CourseDocumentService(documentMapper, courseQueryService, fileService, fileRecordMapper,
                eventPublisher);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void teacherCanAddDocumentToOwnCourse() {
        authenticate(10L, Role.TEACHER);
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

        CourseDocumentVO vo = service.add(1L, new AddCourseDocumentRequest(5L, "第一章讲义", 1, true));

        assertThat(vo.documentId()).isEqualTo(7L);
        assertThat(vo.url()).isEqualTo("https://cdn/doc.pdf");
        verify(documentMapper).insert(any(CourseDocument.class));
    }

    @Test
    void teacherCannotAddDocumentToOthersCourse() {
        authenticate(10L, Role.TEACHER);
        Course course = new Course();
        course.setId(1L);
        course.setTeacherId(99L);
        course.setStatus(CourseStatus.ON_SHELF);
        when(courseQueryService.requireCourse(1L)).thenReturn(course);

        assertThatThrownBy(() -> service.add(1L, new AddCourseDocumentRequest(5L, "讲义", 0, false)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    }

    @Test
    void listForGuestShouldOnlyPreviewDocuments() {
        when(courseQueryService.detail(1L)).thenReturn(detail("ON_SHELF"));
        when(documentMapper.selectList(any())).thenReturn(List.of(document(3L, 5L, true)));
        when(fileRecordMapper.selectBatchIds(any())).thenReturn(List.of(file(5L, 10L)));

        List<CourseDocumentVO> result = service.list(1L);

        assertThat(result).hasSize(1);
        ArgumentCaptor<LambdaQueryWrapper<CourseDocument>> captor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(documentMapper).selectList(captor.capture());
        // BLK-05：游客/未开通学生必须带 freePreview=true 过滤（不再 mock 掉核心过滤器）
        assertThat(captor.getValue().getSqlSegment()).contains("free_preview");
        assertThat(captor.getValue().getSqlSegment()).contains("LIMIT 100");
    }

    @Test
    void listForOwnerTeacherShouldReturnAllDocumentsWithoutPreviewFilter() {
        authenticate(10L, Role.TEACHER);
        when(courseQueryService.detail(1L)).thenReturn(detail("ON_SHELF"));
        when(courseQueryService.requireCourse(1L)).thenReturn(course(1L, 10L));
        when(documentMapper.selectList(any())).thenReturn(List.of(document(3L, 5L, false)));
        when(fileRecordMapper.selectBatchIds(any())).thenReturn(List.of(file(5L, 10L)));

        List<CourseDocumentVO> result = service.list(1L);

        assertThat(result).hasSize(1);
        ArgumentCaptor<LambdaQueryWrapper<CourseDocument>> captor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(documentMapper).selectList(captor.capture());
        assertThat(captor.getValue().getSqlSegment()).doesNotContain("free_preview");
    }

    @Test
    void listForStudentShouldOnlyPreviewDocuments() {
        authenticate(100L, Role.STUDENT);
        when(courseQueryService.detail(1L)).thenReturn(detail("ON_SHELF"));
        when(documentMapper.selectList(any())).thenReturn(List.of());

        service.list(1L);

        ArgumentCaptor<LambdaQueryWrapper<CourseDocument>> captor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(documentMapper).selectList(captor.capture());
        assertThat(captor.getValue().getSqlSegment()).contains("free_preview");
    }

    @Test
    void deleteShouldPublishRagSyncEventAfterDelete() {
        authenticate(10L, Role.TEACHER);
        CourseDocument document = document(7L, 5L, false);
        when(documentMapper.selectById(7L)).thenReturn(document);
        when(courseQueryService.requireCourse(1L)).thenReturn(course(1L, 10L));

        service.delete(1L, 7L);

        verify(documentMapper).deleteById(7L);
        ArgumentCaptor<CourseDocumentDeletedEvent> captor =
                ArgumentCaptor.forClass(CourseDocumentDeletedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue().courseId()).isEqualTo(1L);
        assertThat(captor.getValue().documentId()).isEqualTo(7L);
    }

    @Test
    void deleteByOtherTeacherShouldNotPublishEvent() {
        authenticate(10L, Role.TEACHER);
        when(documentMapper.selectById(7L)).thenReturn(document(7L, 5L, false));
        when(courseQueryService.requireCourse(1L)).thenReturn(course(1L, 99L));

        assertThatThrownBy(() -> service.delete(1L, 7L))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        verify(eventPublisher, never()).publishEvent(any());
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

    private CourseDocument document(long id, long fileId, boolean freePreview) {
        CourseDocument document = new CourseDocument();
        document.setId(id);
        document.setCourseId(1L);
        document.setFileId(fileId);
        document.setTitle("讲义");
        document.setSortOrder(1);
        document.setFreePreview(freePreview);
        return document;
    }

    private Course course(long id, long teacherId) {
        Course course = new Course();
        course.setId(id);
        course.setTeacherId(teacherId);
        return course;
    }

    private CourseDetailVO detail(String status) {
        return new CourseDetailVO(1L, "t", null, null, 10L, "T", "cat", null, List.of(),
                "BEGINNER", 0, 0, status, 0, List.of(),
                OffsetDateTime.parse("2026-12-01T10:00:00+08:00"));
    }

    private void authenticate(long userId, Role role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(userId, role), "token", List.of()));
    }
}

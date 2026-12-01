package com.campuslearn.course.controller;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.course.dto.AddCourseDocumentRequest;
import com.campuslearn.course.service.CourseDocumentService;
import com.campuslearn.course.vo.CourseDocumentVO;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 课程预览文档接口（M1.6）：上传/删除需教师本人或管理员；查看复用课程可见性。
 */
@RestController
@RequestMapping("/api/v1/courses/{courseId}/documents")
public class CourseDocumentController {

    private final CourseDocumentService courseDocumentService;

    public CourseDocumentController(CourseDocumentService courseDocumentService) {
        this.courseDocumentService = courseDocumentService;
    }

    @PreAuthorize("hasAnyRole('TEACHER','OPERATOR','ADMIN')")
    @PostMapping
    public ApiResponse<CourseDocumentVO> add(@PathVariable long courseId,
                                             @Valid @RequestBody AddCourseDocumentRequest request) {
        return ApiResponse.ok(courseDocumentService.add(courseId, request));
    }

    @GetMapping
    public ApiResponse<List<CourseDocumentVO>> list(@PathVariable long courseId) {
        return ApiResponse.ok(courseDocumentService.list(courseId));
    }

    @PreAuthorize("hasAnyRole('TEACHER','OPERATOR','ADMIN')")
    @DeleteMapping("/{documentId}")
    public ApiResponse<Void> delete(@PathVariable long courseId, @PathVariable long documentId) {
        courseDocumentService.delete(courseId, documentId);
        return ApiResponse.ok();
    }
}

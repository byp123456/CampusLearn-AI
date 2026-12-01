package com.campuslearn.course.controller;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.course.dto.CourseStatusRequest;
import com.campuslearn.course.service.CourseCommandService;
import com.campuslearn.course.vo.CourseDetailVO;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理员课程操作（Implements.md §10.4）：强制下架，二次确认 + 审计。
 */
@RestController
@RequestMapping("/api/v1/admin/courses")
public class AdminCourseController {

    private final CourseCommandService courseCommandService;

    public AdminCourseController(CourseCommandService courseCommandService) {
        this.courseCommandService = courseCommandService;
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PatchMapping("/{courseId}/status")
    public ApiResponse<CourseDetailVO> changeStatus(@PathVariable long courseId,
                                                    @Valid @RequestBody CourseStatusRequest request) {
        return ApiResponse.ok(courseCommandService.changeStatus(courseId, request));
    }
}

package com.campuslearn.course.controller;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.course.dto.CourseCreateRequest;
import com.campuslearn.course.dto.CourseStatusRequest;
import com.campuslearn.course.dto.CourseUpdateRequest;
import com.campuslearn.course.service.CourseCommandService;
import com.campuslearn.course.vo.CourseDetailVO;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 课程写接口（Implements.md §4.3–§4.5）：TEACHER（本人课程）/OPERATOR/ADMIN。
 */
@RestController
@RequestMapping("/api/v1/courses")
public class CourseCommandController {

    private final CourseCommandService courseCommandService;

    public CourseCommandController(CourseCommandService courseCommandService) {
        this.courseCommandService = courseCommandService;
    }

    @PreAuthorize("hasAnyRole('TEACHER','OPERATOR','ADMIN')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CourseDetailVO> create(@Valid @RequestBody CourseCreateRequest request) {
        return ApiResponse.ok(courseCommandService.create(request));
    }

    @PreAuthorize("hasAnyRole('TEACHER','OPERATOR','ADMIN')")
    @PutMapping("/{courseId}")
    public ApiResponse<CourseDetailVO> update(@PathVariable long courseId,
                                              @Valid @RequestBody CourseUpdateRequest request) {
        return ApiResponse.ok(courseCommandService.update(courseId, request));
    }

    @PreAuthorize("hasAnyRole('TEACHER','OPERATOR','ADMIN')")
    @PatchMapping("/{courseId}/status")
    public ApiResponse<CourseDetailVO> changeStatus(@PathVariable long courseId,
                                                    @Valid @RequestBody CourseStatusRequest request) {
        return ApiResponse.ok(courseCommandService.changeStatus(courseId, request));
    }
}


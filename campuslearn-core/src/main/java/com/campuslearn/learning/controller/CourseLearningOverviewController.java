package com.campuslearn.learning.controller;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.learning.service.LearningOverviewService;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.learning.vo.LearningOverviewVO;
import com.campuslearn.learning.vo.StudentProgressVO;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 课程学习概览（P1，Implements.md §19.8）：教师本人课程/运营/管理员。
 */
@RestController
@RequestMapping("/api/v1/courses/{courseId}/learning")
public class CourseLearningOverviewController {

    private final LearningOverviewService learningOverviewService;

    public CourseLearningOverviewController(LearningOverviewService learningOverviewService) {
        this.learningOverviewService = learningOverviewService;
    }

    @PreAuthorize("hasAnyRole('TEACHER','OPERATOR','ADMIN')")
    @GetMapping("/overview")
    public ApiResponse<LearningOverviewVO> overview(@PathVariable long courseId) {
        return ApiResponse.ok(learningOverviewService.overview(courseId));
    }

    @PreAuthorize("hasAnyRole('TEACHER','OPERATOR','ADMIN')")
    @GetMapping("/students")
    public ApiResponse<PageResult<StudentProgressVO>> students(
            @PathVariable long courseId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(learningOverviewService.students(courseId, status, page, pageSize));
    }
}


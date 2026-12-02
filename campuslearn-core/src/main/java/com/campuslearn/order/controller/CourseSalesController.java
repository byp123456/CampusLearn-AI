package com.campuslearn.order.controller;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.order.service.CourseSalesService;
import com.campuslearn.order.vo.CourseSalesStatsVO;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 教师端课程销售统计（D-L-14）：教师本人/运营/管理员。
 */
@RestController
@RequestMapping("/api/v1/courses/{courseId}/sales")
public class CourseSalesController {

    private final CourseSalesService courseSalesService;

    public CourseSalesController(CourseSalesService courseSalesService) {
        this.courseSalesService = courseSalesService;
    }

    @PreAuthorize("hasAnyRole('TEACHER','OPERATOR','ADMIN')")
    @GetMapping("/stats")
    public ApiResponse<CourseSalesStatsVO> stats(@PathVariable long courseId) {
        return ApiResponse.ok(courseSalesService.stats(courseId));
    }
}

package com.campuslearn.course.controller;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.course.dto.CourseListQuery;
import com.campuslearn.course.service.CourseQueryService;
import com.campuslearn.course.vo.CourseDetailVO;
import com.campuslearn.course.vo.CourseSummaryVO;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

/**
 * 课程查询接口（Implements.md §4.1/§4.2）：公开访问；排序参数白名单在服务层校验。
 */
@RestController
@RequestMapping("/api/v1/courses")
public class CourseQueryController {

    private final CourseQueryService courseQueryService;

    public CourseQueryController(CourseQueryService courseQueryService) {
        this.courseQueryService = courseQueryService;
    }

    @GetMapping
    public ApiResponse<PageResult<CourseSummaryVO>> list(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String major,
            @RequestParam(required = false) String tags,
            @RequestParam(required = false) String difficulty,
            @RequestParam(required = false) Integer minPrice,
            @RequestParam(required = false) Integer maxPrice,
            @RequestParam(defaultValue = "hot") String sort,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(courseQueryService.list(new CourseListQuery(category, major, splitTags(tags),
                difficulty, minPrice, maxPrice, sort, keyword, page, pageSize)));
    }

    @GetMapping("/{courseId}")
    public ApiResponse<CourseDetailVO> detail(@PathVariable long courseId) {
        return ApiResponse.ok(courseQueryService.detail(courseId));
    }

    /**
     * 教师/运营/管理员的管理列表（含未上架课程）。契约未定义，登记为 D-M1-12 扩展。
     */
    @PreAuthorize("hasAnyRole('TEACHER','OPERATOR','ADMIN')")
    @GetMapping("/manage")
    public ApiResponse<PageResult<CourseSummaryVO>> manage(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(courseQueryService.listManaged(keyword, status, page, pageSize));
    }

    private List<String> splitTags(String tags) {
        if (tags == null || tags.isBlank()) {
            return null;
        }
        return Arrays.stream(tags.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .toList();
    }
}

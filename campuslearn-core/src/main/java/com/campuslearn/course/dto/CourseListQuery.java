package com.campuslearn.course.dto;

import java.util.List;

/**
 * 课程列表查询条件（由 Controller 从 query 参数解析；sort 白名单在服务层映射，禁止拼 SQL）。
 */
public record CourseListQuery(
        String category,
        String major,
        List<String> tags,
        String difficulty,
        Integer minPrice,
        Integer maxPrice,
        String sort,
        String keyword,
        int page,
        int pageSize) {
}

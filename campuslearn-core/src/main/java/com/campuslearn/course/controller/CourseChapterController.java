package com.campuslearn.course.controller;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.course.dto.ChapterCreateRequest;
import com.campuslearn.course.dto.ChapterReorderRequest;
import com.campuslearn.course.dto.ChapterUpdateRequest;
import com.campuslearn.course.service.CourseChapterService;
import com.campuslearn.course.vo.ChapterAdminVO;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 教师端章节/课时管理（Implements.md §19 学习管理扩展，D-L-12）：教师本人/运营/管理员。
 */
@RestController
@RequestMapping("/api/v1/courses/{courseId}/chapters")
public class CourseChapterController {

    private final CourseChapterService courseChapterService;

    public CourseChapterController(CourseChapterService courseChapterService) {
        this.courseChapterService = courseChapterService;
    }

    @PreAuthorize("hasAnyRole('TEACHER','OPERATOR','ADMIN')")
    @GetMapping("/manage")
    public ApiResponse<List<ChapterAdminVO>> manage(@PathVariable long courseId,
                                                   @RequestParam(defaultValue = "false") boolean includeDeleted) {
        return ApiResponse.ok(courseChapterService.listForManage(courseId, includeDeleted));
    }

    @PreAuthorize("hasAnyRole('TEACHER','OPERATOR','ADMIN')")
    @PostMapping
    public ApiResponse<ChapterAdminVO> create(@PathVariable long courseId,
                                              @Valid @RequestBody ChapterCreateRequest request) {
        return ApiResponse.ok(courseChapterService.create(courseId, request));
    }

    @PreAuthorize("hasAnyRole('TEACHER','OPERATOR','ADMIN')")
    @PutMapping("/{chapterId}")
    public ApiResponse<ChapterAdminVO> update(@PathVariable long courseId, @PathVariable long chapterId,
                                              @Valid @RequestBody ChapterUpdateRequest request) {
        return ApiResponse.ok(courseChapterService.update(courseId, chapterId, request));
    }

    @PreAuthorize("hasAnyRole('TEACHER','OPERATOR','ADMIN')")
    @PatchMapping("/order")
    public ApiResponse<Void> reorder(@PathVariable long courseId,
                                     @Valid @RequestBody ChapterReorderRequest request) {
        courseChapterService.reorder(courseId, request);
        return ApiResponse.ok();
    }

    @PreAuthorize("hasAnyRole('TEACHER','OPERATOR','ADMIN')")
    @DeleteMapping("/{chapterId}")
    public ApiResponse<Void> delete(@PathVariable long courseId, @PathVariable long chapterId,
                                    @RequestParam(defaultValue = "false") boolean force) {
        courseChapterService.delete(courseId, chapterId, force);
        return ApiResponse.ok();
    }
}

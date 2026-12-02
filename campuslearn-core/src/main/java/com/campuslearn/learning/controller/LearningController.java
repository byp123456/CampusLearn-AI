package com.campuslearn.learning.controller;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.common.ratelimit.RateLimitService;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.learning.dto.LearningProgressRequest;
import com.campuslearn.learning.service.LearningService;
import com.campuslearn.learning.vo.ContinueLearningVO;
import com.campuslearn.learning.vo.EnrollmentVO;
import com.campuslearn.learning.vo.LearningCourseDetailVO;
import com.campuslearn.learning.vo.LearningRecordVO;
import com.campuslearn.learning.vo.MyLearningItemVO;
import com.campuslearn.learning.vo.ProgressReportVO;
import com.campuslearn.course.api.CourseDocumentInfo;

import java.util.List;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 学习模块接口（Implements.md §19，/api/v1/learning）：仅本人学习数据。
 */
@RestController
@RequestMapping("/api/v1/learning")
public class LearningController {

    private final LearningService learningService;
    private final RateLimitService rateLimitService;

    public LearningController(LearningService learningService, RateLimitService rateLimitService) {
        this.learningService = learningService;
        this.rateLimitService = rateLimitService;
    }

    @PostMapping("/courses/{courseId}/enroll")
    public ApiResponse<EnrollmentVO> enroll(@PathVariable long courseId) {
        return ApiResponse.ok(learningService.enroll(courseId));
    }

    @GetMapping("/courses")
    public ApiResponse<PageResult<MyLearningItemVO>> myCourses(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(learningService.myCourses(status, page, pageSize));
    }

    @GetMapping("/courses/{courseId}")
    public ApiResponse<LearningCourseDetailVO> detail(@PathVariable long courseId) {
        return ApiResponse.ok(learningService.detail(courseId));
    }

    @PutMapping("/courses/{courseId}/chapters/{chapterId}/progress")
    public ApiResponse<ProgressReportVO> reportProgress(@PathVariable long courseId,
                                                        @PathVariable long chapterId,
                                                        @Valid @RequestBody LearningProgressRequest request) {
        // 限流在事务外执行，避免远程调用混入 DB 事务（AGENTS §5.1）
        rateLimitService.checkLearningProgress(CurrentUser.id());
        return ApiResponse.ok(learningService.reportProgress(courseId, chapterId, request));
    }

    @GetMapping("/courses/{courseId}/records")
    public ApiResponse<PageResult<LearningRecordVO>> records(@PathVariable long courseId,
                                                             @RequestParam(required = false) String recordType,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(learningService.records(courseId, recordType, page, pageSize));
    }

    @GetMapping("/continue")
    public ApiResponse<ContinueLearningVO> continueLearning() {
        return ApiResponse.ok(learningService.continueLearning());
    }

    @GetMapping("/courses/{courseId}/documents")
    public ApiResponse<List<CourseDocumentInfo>> documents(@PathVariable long courseId) {
        return ApiResponse.ok(learningService.documents(courseId));
    }
}


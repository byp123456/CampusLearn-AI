package com.campuslearn.learning.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campuslearn.common.api.PageGuard;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.common.enums.LearningStatus;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.course.api.CourseLearningInfo;
import com.campuslearn.course.api.CourseQueryApi;
import com.campuslearn.learning.domain.LearningProgressMerger;
import com.campuslearn.learning.domain.LearningStatusParser;
import com.campuslearn.learning.entity.LearningEnrollment;
import com.campuslearn.learning.mapper.LearningChapterProgressMapper;
import com.campuslearn.learning.mapper.LearningEnrollmentMapper;
import com.campuslearn.learning.vo.LearningOverviewVO;
import com.campuslearn.learning.vo.StudentProgressVO;
import com.campuslearn.user.api.UserQueryService;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 课程学习概览实现：教师仅本人课程，OPERATOR/ADMIN 全部（§19.8）。
 *
 * <p>MAJ-06/D-L-19：学生学习进度按「当前未删除章节」重算 total/completed/progress
 * （一页只发 1 次聚合查询，避免 N+1），且非完成档案不会因章节软删除被推导为 COMPLETED。
 */
@Service
public class LearningOverviewServiceImpl implements LearningOverviewService {

    private final LearningEnrollmentMapper enrollmentMapper;
    private final LearningChapterProgressMapper chapterProgressMapper;
    private final CourseQueryApi courseQueryApi;
    private final UserQueryService userQueryService;

    public LearningOverviewServiceImpl(LearningEnrollmentMapper enrollmentMapper,
                                       LearningChapterProgressMapper chapterProgressMapper,
                                       CourseQueryApi courseQueryApi,
                                       UserQueryService userQueryService) {
        this.enrollmentMapper = enrollmentMapper;
        this.chapterProgressMapper = chapterProgressMapper;
        this.courseQueryApi = courseQueryApi;
        this.userQueryService = userQueryService;
    }

    @Override
    public LearningOverviewVO overview(long courseId) {
        requireOverviewPermission(courseId);
        Map<String, Object> row = enrollmentMapper.selectOverview(courseId);
        long learners = number(row, "learnerCount");
        long completed = number(row, "completedLearnerCount");
        long average = number(row, "averageProgressPercent");
        long active7d = number(row, "last7dActiveLearnerCount");
        int rate = learners == 0 ? 0 : (int) Math.round(completed * 100.0 / learners);
        return new LearningOverviewVO(courseId, learners, completed, rate, (int) average, active7d);
    }

    @Override
    public PageResult<StudentProgressVO> students(long courseId, String status, int page, int pageSize) {
        CourseLearningInfo course = requireOverviewPermission(courseId);
        PageGuard.validate(page, pageSize);
        List<Long> chapterIds = course.chapters() == null ? List.of()
                : course.chapters().stream().map(CourseLearningInfo.ChapterInfo::chapterId).toList();
        int totalChapters = chapterIds.size();

        LambdaQueryWrapper<LearningEnrollment> wrapper = new LambdaQueryWrapper<LearningEnrollment>()
                .eq(LearningEnrollment::getCourseId, courseId);
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            // MAJ-02：非法状态 → 400/1001（复用公共解析器）
            wrapper.eq(LearningEnrollment::getStatus, LearningStatusParser.parse(status));
        }
        wrapper.orderByDesc(LearningEnrollment::getLastStudiedAt).orderByDesc(LearningEnrollment::getId);
        Page<LearningEnrollment> result = enrollmentMapper.selectPage(new Page<>(page, pageSize), wrapper);
        if (result.getRecords().isEmpty()) {
            return new PageResult<>(List.of(), result.getCurrent(), result.getSize(),
                    result.getTotal(), result.getPages());
        }
        List<Long> userIds = result.getRecords().stream().map(LearningEnrollment::getUserId).toList();
        Map<Long, String> nicknames = userQueryService.nicknamesOf(userIds);
        Map<Long, ChapterAggregate> aggregates = loadAggregates(courseId, chapterIds, userIds);

        List<StudentProgressVO> records = result.getRecords().stream().map(enrollment -> {
            ChapterAggregate aggregate = aggregates.getOrDefault(enrollment.getUserId(), ChapterAggregate.EMPTY);
            boolean completed = enrollment.getStatus() == LearningStatus.COMPLETED;
            int progressPercent = completed ? 100
                    : LearningProgressMerger.coursePercent(aggregate.progressSum(), totalChapters);
            String displayStatus = completed
                    ? LearningStatus.COMPLETED.name()
                    : LearningProgressMerger.deriveNonTerminalStatus(
                            progressPercent, aggregate.completedChapters()).name();
            return new StudentProgressVO(
                    enrollment.getUserId(),
                    nicknames.getOrDefault(enrollment.getUserId(), "用户#" + enrollment.getUserId()),
                    displayStatus,
                    progressPercent,
                    aggregate.completedChapters(),
                    totalChapters,
                    enrollment.getLastStudiedAt() == null ? null
                            : enrollment.getLastStudiedAt().atZone(ZoneId.of("Asia/Shanghai")).toOffsetDateTime(),
                    enrollment.getCreatedAt() == null ? null
                            : enrollment.getCreatedAt().atZone(ZoneId.of("Asia/Shanghai")).toOffsetDateTime());
        }).toList();
        return new PageResult<>(records, result.getCurrent(), result.getSize(), result.getTotal(), result.getPages());
    }

    private Map<Long, ChapterAggregate> loadAggregates(long courseId, List<Long> chapterIds, List<Long> userIds) {
        if (chapterIds.isEmpty() || userIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, ChapterAggregate> aggregates = new HashMap<>();
        for (Map<String, Object> row : chapterProgressMapper.selectChapterAggregates(courseId, chapterIds, userIds)) {
            Object userId = row.get("userId");
            if (userId instanceof Number id) {
                aggregates.put(id.longValue(), new ChapterAggregate(
                        intValue(row.get("completedChapters")), intValue(row.get("progressSum"))));
            }
        }
        return aggregates;
    }

    private CourseLearningInfo requireOverviewPermission(long courseId) {
        var user = CurrentUser.get();
        CourseLearningInfo course = courseQueryApi.learningCourse(courseId);
        if (user.role() == Role.TEACHER && course.teacherId() != user.userId()) {
            throw new BizException(ErrorCode.FORBIDDEN, "只能查看本人课程的学习数据");
        }
        if (user.role() != Role.TEACHER && user.role() != Role.OPERATOR && user.role() != Role.ADMIN) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        return course;
    }

    private long number(Map<String, Object> row, String key) {
        if (row == null) {
            return 0L;
        }
        Object value = row.get(key);
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private static int intValue(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    /** 一页学生的当前章节聚合（一次 SQL 批量返回）。 */
    private record ChapterAggregate(int completedChapters, int progressSum) {
        static final ChapterAggregate EMPTY = new ChapterAggregate(0, 0);
    }
}

package com.campuslearn.learning.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campuslearn.learning.api.LearningAccessApi;
import com.campuslearn.learning.entity.LearningEnrollment;
import com.campuslearn.learning.mapper.LearningEnrollmentMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * {@link LearningAccessApi} 的实现（M2 T2.9）：只读查询学习档案中的课程 ID。
 *
 * <p>为什么在 learning 模块内实现：{@code learning_enrollments} 属于学习模块私有表，
 * 按 AGENTS §3.1 只能由同模块 Service 访问，AI 适配层只经 {@link LearningAccessApi} 拿结果。
 * 查询按 {@code last_studied_at DESC, id DESC} 排序（{@code NULL} 在 MySQL DESC 中排最后），
 * 走 {@code uk_learning_enrollments_user_course(user_id, course_id)} 前缀索引，无 N+1。
 */
@Service
public class LearningAccessServiceImpl implements LearningAccessApi {

    /** 可访问课程硬上限：AI 内部请求体与 ai-service 检索范围防护。 */
    static final int MAX_ACCESSIBLE_COURSES = 200;

    private final LearningEnrollmentMapper enrollmentMapper;

    public LearningAccessServiceImpl(LearningEnrollmentMapper enrollmentMapper) {
        this.enrollmentMapper = enrollmentMapper;
    }

    @Override
    public List<Long> accessibleCourseIds(long userId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, MAX_ACCESSIBLE_COURSES));
        List<LearningEnrollment> rows = enrollmentMapper.selectList(
                new LambdaQueryWrapper<LearningEnrollment>()
                        .eq(LearningEnrollment::getUserId, userId)
                        .orderByDesc(LearningEnrollment::getLastStudiedAt)
                        .orderByDesc(LearningEnrollment::getId)
                        .last("LIMIT " + safeLimit));
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        Set<Long> courseIds = new LinkedHashSet<>(rows.size());
        for (LearningEnrollment row : rows) {
            if (row != null && row.getCourseId() != null) {
                courseIds.add(row.getCourseId());
            }
        }
        return new ArrayList<>(courseIds);
    }
}

package com.campuslearn.course.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campuslearn.common.enums.CourseStatus;
import com.campuslearn.common.util.TagNormalizer;
import com.campuslearn.course.api.CourseRecommendApi;
import com.campuslearn.course.entity.Course;
import com.campuslearn.course.mapper.CourseMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@link CourseRecommendApi} 实现（M3 T3.1）：推荐候选/课程快照只读查询。
 *
 * <p>为什么实现在 course 模块内：{@code courses} 属于课程模块私有表，按 AGENTS §3.1 只能由同模块
 * Service 访问；推荐模块只经 {@link CourseRecommendApi} 拿只读视图，不触碰 Entity/Mapper。
 *
 * <p>查询设计（AGENTS §5.2）：
 * <ul>
 *   <li>候选查询是<b>单次批量查询</b>：{@code status='ON_SHELF' AND id NOT IN (...) ORDER BY student_count DESC, id DESC LIMIT n}，
 *       走 {@code idx_courses_status_hot(status, student_count)} 反向扫描；</li>
 *   <li>快照查询用 {@code selectBatchIds} 一次取回，禁止循环 selectById；</li>
 *   <li>limit 一律收敛到 {@code [1, MAX_CANDIDATES]}，禁止无上限 selectList 返回前端。</li>
 * </ul>
 */
@Service
public class CourseRecommendServiceImpl implements CourseRecommendApi {

    private final CourseMapper courseMapper;

    public CourseRecommendServiceImpl(CourseMapper courseMapper) {
        this.courseMapper = courseMapper;
    }

    @Override
    public List<RecommendCourse> onShelfCandidates(Collection<Long> excludeCourseIds, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, MAX_CANDIDATES));
        Set<Long> excludes = distinctIds(excludeCourseIds);
        LambdaQueryWrapper<Course> wrapper = new LambdaQueryWrapper<Course>()
                .eq(Course::getStatus, CourseStatus.ON_SHELF)
                .notIn(!excludes.isEmpty(), Course::getId, excludes)
                // 倒序扫描 idx_courses_status_hot(status, student_count)（InnoDB 二级索引隐含 PK）：
                // student_count DESC, id DESC 可走反向索引扫描，无 filesort；最终排序由推荐打分器稳定排序保证。
                .orderByDesc(Course::getStudentCount)
                .orderByDesc(Course::getId)
                .last("LIMIT " + safeLimit);
        List<Course> courses = courseMapper.selectList(wrapper);
        if (courses == null || courses.isEmpty()) {
            return List.of();
        }
        List<RecommendCourse> candidates = new ArrayList<>(courses.size());
        for (Course course : courses) {
            if (course != null && course.getId() != null) {
                candidates.add(toRecommendCourse(course));
            }
        }
        return candidates;
    }

    @Override
    public Map<Long, RecommendCourse> courseSnapshots(Collection<Long> courseIds) {
        Set<Long> distinct = distinctIds(courseIds);
        if (distinct.isEmpty()) {
            return Map.of();
        }
        List<Course> courses = courseMapper.selectBatchIds(distinct);
        if (courses == null || courses.isEmpty()) {
            return Map.of();
        }
        Map<Long, RecommendCourse> snapshots = new HashMap<>(courses.size());
        for (Course course : courses) {
            if (course != null && course.getId() != null) {
                snapshots.put(course.getId(), toRecommendCourse(course));
            }
        }
        return snapshots;
    }

    private static RecommendCourse toRecommendCourse(Course course) {
        return new RecommendCourse(
                course.getId(),
                course.getTitle(),
                course.getCoverUrl(),
                course.getPriceCent() == null ? 0 : course.getPriceCent(),
                course.getCategory(),
                course.getMajor(),
                normalizeTags(course.getTags()),
                course.getStudentCount() == null ? 0 : course.getStudentCount());
    }

    /** 标签只读归一化（课程写入时已归一化；这里防御历史脏数据，不抛业务异常）。 */
    private static List<String> normalizeTags(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return List.of();
        }
        try {
            List<String> normalized = TagNormalizer.normalize(tags);
            return normalized == null ? List.of() : normalized;
        } catch (RuntimeException ex) {
            // 历史脏数据超过 10 个标签：截断而不是让推荐 5xx（只读路径，不修改数据）
            return tags.stream()
                    .filter(tag -> tag != null && !tag.isBlank())
                    .map(tag -> tag.trim().toLowerCase(java.util.Locale.ROOT))
                    .distinct()
                    .limit(TagNormalizer.MAX_TAGS)
                    .toList();
        }
    }

    private static Set<Long> distinctIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Set.of();
        }
        Set<Long> distinct = new LinkedHashSet<>(ids.size());
        for (Long id : ids) {
            if (id != null && id > 0) {
                distinct.add(id);
            }
        }
        return distinct;
    }
}

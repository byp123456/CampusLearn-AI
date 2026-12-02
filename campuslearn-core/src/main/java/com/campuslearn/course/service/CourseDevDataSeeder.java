package com.campuslearn.course.service;

import com.campuslearn.common.enums.CourseStatus;
import com.campuslearn.common.enums.Difficulty;
import com.campuslearn.course.entity.Course;
import com.campuslearn.course.entity.CourseChapter;
import com.campuslearn.course.mapper.CourseChapterMapper;
import com.campuslearn.course.mapper.CourseMapper;
import com.campuslearn.user.api.UserQueryService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 仅 {@code local} profile 生效的课程演示数据种子（幂等：课程表非空则跳过）。
 *
 * <p>含 6 门已上架课程与章节，覆盖不同分类/难度/价格，便于前端列表、筛选与详情联调。
 * 教师归属 {@code teacher_dev}；该账号不存在时跳过并告警。
 *
 * <p>MAJ-05：种子在 Flyway V8 校准**之后**执行，因此不得写入静态学习人数——
 * {@code student_count} 一律从 0 开始，与干净库的 {@code learning_enrollments} 实际数保持一致
 * （AC-T-07：学习人数 = 学习档案数）。真实人数由开通学习 API 递增。
 */
@Slf4j
@Component
@Profile("local")
public class CourseDevDataSeeder implements ApplicationRunner {

    private static final String TEACHER_USERNAME = "teacher_dev";

    private final CourseMapper courseMapper;
    private final CourseChapterMapper chapterMapper;
    private final UserQueryService userQueryService;

    public CourseDevDataSeeder(CourseMapper courseMapper, CourseChapterMapper chapterMapper,
                               UserQueryService userQueryService) {
        this.courseMapper = courseMapper;
        this.chapterMapper = chapterMapper;
        this.userQueryService = userQueryService;
    }

    @Override
    public void run(ApplicationArguments args) {
        Long existing = courseMapper.selectCount(null);
        if (existing != null && existing > 0) {
            log.info("[course-seed] 课程表已有 {} 条数据，跳过种子", existing);
            return;
        }
        Long teacherId = userQueryService.userIdByUsername(TEACHER_USERNAME).orElse(null);
        if (teacherId == null) {
            log.warn("[course-seed] 未找到 {}，跳过课程种子（请检查 DevDataSeeder）", TEACHER_USERNAME);
            return;
        }
        int count = 0;
        count += seedCourse(teacherId, "Java 后端实战：Spring Boot 3 与微服务", "backend",
                "计算机科学与技术", Difficulty.INTERMEDIATE, 9900,
                List.of("java", "spring", "微服务"), List.of(
                        "Spring Boot 3 快速上手", "依赖注入与自动配置", "REST API 与统一响应",
                        "MyBatis-Plus 数据访问", "事务与并发控制"));
        count += seedCourse(teacherId, "数据结构与算法（校招强化）", "foundation",
                "计算机科学与技术", Difficulty.ADVANCED, 12900,
                List.of("算法", "数据结构", "校招"), List.of(
                        "复杂度分析与数组", "链表/栈/队列", "二叉树与递归", "图与最短路径", "动态规划"));
        count += seedCourse(teacherId, "MySQL 性能优化与索引设计", "database",
                "软件工程", Difficulty.INTERMEDIATE, 6900,
                List.of("mysql", "索引", "性能优化"), List.of(
                        "B+ 树与索引原理", "执行计划 EXPLAIN", "慢查询诊断", "分库分表入门"));
        count += seedCourse(teacherId, "Redis 缓存架构与实战", "backend",
                "软件工程", Difficulty.INTERMEDIATE, 7900,
                List.of("redis", "缓存", "高并发"), List.of(
                        "数据类型与适用场景", "缓存穿透/击穿/雪崩", "分布式锁与 Lua", "缓存一致性策略"));
        count += seedCourse(teacherId, "AI 应用开发：RAG 与向量检索", "ai",
                "人工智能", Difficulty.ADVANCED, 15900,
                List.of("ai", "rag", "pgvector"), List.of(
                        "RAG 架构总览", "文档切分与 embedding", "pgvector 相似度检索", "引用与低置信兜底"));
        count += seedCourse(teacherId, "Web 前端入门：Vue 3 + TypeScript", "frontend",
                "软件工程", Difficulty.BEGINNER, 4900,
                List.of("vue", "typescript", "前端"), List.of(
                        "Vue 3 组合式 API", "组件与路由", "Pinia 状态管理", "与后端接口联调"));
        log.info("[course-seed] 已创建 {} 门演示课程（含章节），教师ID={}", count, teacherId);
    }

    private int seedCourse(long teacherId, String title, String category, String major,
                           Difficulty difficulty, int priceCent,
                           List<String> tags, List<String> chapters) {
        Course course = new Course();
        course.setTitle(title);
        course.setDescription(title + "：面向 CampusLearn AI 演示课程的示例描述，覆盖核心知识点与实践路径。");
        course.setTeacherId(teacherId);
        course.setCategory(category);
        course.setMajor(major);
        course.setTags(tags);
        course.setDifficulty(difficulty);
        course.setPriceCent(priceCent);
        // MAJ-05/D-L-22：学生人数以学习档案为准，种子从 0 开始（禁止静态演示人数）
        course.setStudentCount(0);
        course.setStatus(CourseStatus.ON_SHELF);
        course.setVersion(0);
        courseMapper.insert(course);

        int order = 1;
        for (String chapterTitle : chapters) {
            CourseChapter chapter = new CourseChapter();
            chapter.setCourseId(course.getId());
            chapter.setTitle(chapterTitle);
            chapter.setSortOrder(order++);
            chapterMapper.insert(chapter);
        }
        return 1;
    }
}

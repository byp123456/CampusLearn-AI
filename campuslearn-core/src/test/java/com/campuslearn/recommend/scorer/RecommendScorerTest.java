package com.campuslearn.recommend.scorer;

import com.campuslearn.course.api.CourseRecommendApi.RecommendCourse;
import com.campuslearn.recommend.enums.ReasonType;
import com.campuslearn.recommend.scorer.RecommendScorer.ScoredCourse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * 推荐打分器单测（M3 T3.2/T3.3；D-M3-02/D-M3-03 冻结口径）。
 *
 * <p>锁定：冷启动公式 0.55 tag + 0.25 major + 0.20 hot、同批 min-max 归一（全相同 → 0）、
 * 行为相似 0.5 tagOverlap + 0.3 category + 0.2 tagWeight、稳定排序、理由类型。
 */
class RecommendScorerTest {

    private final RecommendScorer scorer = new RecommendScorer();

    // ------------------------------------------------------------------ 冷启动

    @Test
    @DisplayName("冷启动：空候选返回空列表，不抛异常")
    void coldStart_emptyCandidates() {
        assertThat(scorer.coldStart(null, "软件工程", List.of("java"))).isEmpty();
        assertThat(scorer.coldStart(List.of(), "软件工程", List.of("java"))).isEmpty();
    }

    @Test
    @DisplayName("冷启动无标签：按热门归一打分（0.20 hot），reasonType=RULE_HOT、理由=热门课程")
    void coldStart_noTags_usesHot() {
        List<ScoredCourse> scored = scorer.coldStart(List.of(
                course(1L, "热门课", 100, "backend", null),
                course(2L, "冷门课", 0, "backend", null)), null, List.of());

        assertThat(scored).hasSize(2);
        assertThat(scored.get(0).course().courseId()).isEqualTo(1L);
        assertThat(scored.get(0).score()).isCloseTo(0.20d, within(1e-9));
        assertThat(scored.get(0).reasonType()).isEqualTo(ReasonType.RULE_HOT);
        assertThat(scored.get(0).reason()).isEqualTo("热门课程");
        assertThat(scored.get(1).score()).isCloseTo(0.0d, within(1e-9));
    }

    @Test
    @DisplayName("冷启动全部 studentCount 相同：hotScore=0，按 courseId 稳定升序")
    void coldStart_allSameStudentCount_hotZero_stableOrder() {
        List<ScoredCourse> scored = scorer.coldStart(List.of(
                course(20L, "B", 50, null, null),
                course(10L, "A", 50, null, null)), null, List.of());

        assertThat(scored).extracting(item -> item.course().courseId()).containsExactly(10L, 20L);
        assertThat(scored).allSatisfy(item -> {
            assertThat(item.hotScore()).isZero();
            assertThat(item.score()).isZero();
        });
    }

    @Test
    @DisplayName("冷启动标签交并比：tagScore=0.55*Jaccard，标签命中优先于热门，reasonType=RULE_TAG")
    void coldStart_tagJaccard_priorityOverHot() {
        List<ScoredCourse> scored = scorer.coldStart(List.of(
                course(1L, "Python 热门", 1000, "backend", null, "python"),
                course(2L, "Java 标签课", 0, "backend", null, "java", "spring")),
                null, List.of("java", "spring"));

        assertThat(scored.get(0).course().courseId()).isEqualTo(2L);
        // 候选 2：交并比 = 2/2 = 1 → 0.55；候选 1：0
        assertThat(scored.get(0).tagScore()).isCloseTo(1.0d, within(1e-9));
        assertThat(scored.get(0).score()).isCloseTo(0.55d, within(1e-9));
        assertThat(scored.get(0).reasonType()).isEqualTo(ReasonType.RULE_TAG);
        assertThat(scored.get(0).reason()).contains("java").contains("spring");
        assertThat(scored.get(1).tagScore()).isZero();
        assertThat(scored.get(1).reasonType()).isEqualTo(ReasonType.RULE_HOT);
    }

    @Test
    @DisplayName("冷启动标签部分命中：Jaccard=1/2，分项与总分符合公式")
    void coldStart_partialTagOverlap() {
        List<ScoredCourse> scored = scorer.coldStart(
                List.of(course(1L, "Java 课", 0, null, null, "java")),
                null, List.of("java", "spring"));

        assertThat(scored.get(0).tagScore()).isCloseTo(0.5d, within(1e-9));
        assertThat(scored.get(0).score()).isCloseTo(0.55d * 0.5d, within(1e-9));
    }

    @Test
    @DisplayName("冷启动专业匹配：majorScore=1，reason=同专业热门课程，reasonType=RULE_HOT")
    void coldStart_majorMatch() {
        List<ScoredCourse> scored = scorer.coldStart(List.of(
                course(1L, "同专业课", 10, "backend", "软件工程"),
                course(2L, "其他专业课", 20, "backend", "数学")),
                "软件工程", List.of());

        assertThat(scored.get(0).course().courseId()).isEqualTo(1L);
        assertThat(scored.get(0).majorScore()).isEqualTo(1.0d);
        assertThat(scored.get(0).reasonType()).isEqualTo(ReasonType.RULE_HOT);
        assertThat(scored.get(0).reason()).contains("同专业热门课程").contains("软件工程");
        assertThat(scored.get(1).majorScore()).isZero();
    }

    @Test
    @DisplayName("冷启动专业匹配大小写/空白不敏感")
    void coldStart_majorMatch_ignoresCaseAndBlank() {
        List<ScoredCourse> scored = scorer.coldStart(
                List.of(course(1L, "课", 0, null, " Software Engineering ")),
                "software engineering", List.of());
        assertThat(scored.get(0).majorScore()).isEqualTo(1.0d);
    }

    @Test
    @DisplayName("冷启动稳定排序：分数/热门人数相同 → courseId 升序")
    void coldStart_tieBreakByCourseId() {
        List<ScoredCourse> scored = scorer.coldStart(List.of(
                course(30L, "C", 10, null, null),
                course(10L, "A", 10, null, null),
                course(20L, "B", 10, null, null)), null, List.of());

        assertThat(scored).extracting(item -> item.course().courseId())
                .containsExactly(10L, 20L, 30L);
    }

    // ------------------------------------------------------------------ 行为相似

    @Test
    @DisplayName("行为相似：最近课程标签重合 → 0.5 tagOverlap，reason=SIMILAR_COURSE 且引用课程名")
    void behavior_tagOverlap() {
        List<ScoredCourse> scored = scorer.behavior(
                List.of(course(1L, "Java 进阶", 0, null, null, "java")),
                List.of(course(100L, "Java 基础", 0, null, null, "java")),
                Map.of());

        ScoredCourse item = scored.get(0);
        assertThat(item.similarity()).isCloseTo(0.5d, within(1e-9));
        assertThat(item.reasonType()).isEqualTo(ReasonType.SIMILAR_COURSE);
        assertThat(item.reason()).contains("与你最近学习的《Java 基础》相似");
    }

    @Test
    @DisplayName("行为相似：分类匹配 → 0.3 categoryMatch")
    void behavior_categoryMatch() {
        List<ScoredCourse> scored = scorer.behavior(
                List.of(course(1L, "后端课", 0, "backend", null)),
                List.of(course(100L, "最近后端课", 0, "backend", null)),
                Map.of());

        assertThat(scored.get(0).similarity()).isCloseTo(0.3d, within(1e-9));
        assertThat(scored.get(0).reason()).contains("课程分类「backend」相似");
    }

    @Test
    @DisplayName("行为相似：tagWeights 归一 → 0.2 * min(1, 命中权重/总权重)")
    void behavior_tagWeightNorm() {
        List<ScoredCourse> scored = scorer.behavior(
                List.of(course(1L, "Java 课", 0, null, null, "java")),
                List.of(),
                Map.of("java", 3, "spring", 1));

        // tagOverlap: candidate {java} vs recentTagSet {java,spring} = 1/2 = 0.5 → 0.25
        // tagWeightNorm: 3/4 = 0.75 → 0.2*0.75 = 0.15；合计 0.4
        ScoredCourse item = scored.get(0);
        assertThat(item.hotScore()).isCloseTo(0.75d, within(1e-9));
        assertThat(item.similarity()).isCloseTo(0.4d, within(1e-9));
        assertThat(item.reason()).contains("学习兴趣标签");
    }

    @Test
    @DisplayName("行为相似：无画像信号 → similarity 全 0（由调用方用冷启动补位）")
    void behavior_noSignals() {
        List<ScoredCourse> scored = scorer.behavior(
                List.of(course(1L, "课", 10, null, null, "java")), List.of(), Map.of());
        assertThat(scored.get(0).similarity()).isZero();
    }

    @Test
    @DisplayName("行为相似稳定排序：similarity desc → studentCount desc → courseId asc")
    void behavior_stableSort() {
        List<ScoredCourse> scored = scorer.behavior(
                List.of(
                        course(3L, "同分类低人数", 10, "backend", null),
                        course(2L, "同分类高人数", 99, "backend", null),
                        course(1L, "无信号", 100, null, null)),
                List.of(course(100L, "最近", 0, "backend", null)),
                Map.of());

        assertThat(scored).extracting(item -> item.course().courseId())
                .containsExactly(2L, 3L, 1L);
    }

    @Test
    @DisplayName("行为相似：最近课程不存在（快照缺失）时按空画像信号处理，不抛异常")
    void behavior_missingRecentSnapshots() {
        List<ScoredCourse> scored = scorer.behavior(
                List.of(course(1L, "课", 0, "backend", null)), List.of(), Map.of());
        assertThat(scored).hasSize(1);
    }

    // ------------------------------------------------------------------ helpers

    private static RecommendCourse course(long id, String title, int studentCount, String category,
                                          String major, String... tags) {
        return new RecommendCourse(id, title, null, 0, category, major, List.of(tags), studentCount);
    }
}

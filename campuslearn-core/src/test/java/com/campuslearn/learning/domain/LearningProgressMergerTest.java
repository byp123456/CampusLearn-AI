package com.campuslearn.learning.domain;

import com.campuslearn.common.enums.LearningStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class LearningProgressMergerTest {

    @Test
    void percentShouldOnlyMoveForward() {
        assertThat(LearningProgressMerger.mergedPercent(50, 30)).isEqualTo(50);
        assertThat(LearningProgressMerger.mergedPercent(30, 80)).isEqualTo(80);
        assertThat(LearningProgressMerger.mergedPercent(80, 80)).isEqualTo(80);
        assertThat(LearningProgressMerger.mergedPercent(0, 0)).isZero();
    }

    @Test
    void percentShouldClampOutOfRange() {
        assertThat(LearningProgressMerger.clampPercent(-5)).isZero();
        assertThat(LearningProgressMerger.clampPercent(150)).isEqualTo(100);
    }

    @Test
    void chapterStatusShouldBeDerivedFromPercent() {
        assertThat(LearningProgressMerger.deriveChapterStatus(0)).isEqualTo(LearningStatus.NOT_STARTED);
        assertThat(LearningProgressMerger.deriveChapterStatus(1)).isEqualTo(LearningStatus.IN_PROGRESS);
        assertThat(LearningProgressMerger.deriveChapterStatus(99)).isEqualTo(LearningStatus.IN_PROGRESS);
        assertThat(LearningProgressMerger.deriveChapterStatus(100)).isEqualTo(LearningStatus.COMPLETED);
    }

    @Test
    void statusShouldNeverRegress() {
        assertThat(LearningProgressMerger.mergeStatus(LearningStatus.COMPLETED, LearningStatus.IN_PROGRESS))
                .isEqualTo(LearningStatus.COMPLETED);
        assertThat(LearningProgressMerger.mergeStatus(LearningStatus.IN_PROGRESS, LearningStatus.NOT_STARTED))
                .isEqualTo(LearningStatus.IN_PROGRESS);
        assertThat(LearningProgressMerger.mergeStatus(LearningStatus.NOT_STARTED, LearningStatus.IN_PROGRESS))
                .isEqualTo(LearningStatus.IN_PROGRESS);
    }

    @Test
    void completionTransitionOnlyOnce() {
        assertThat(LearningProgressMerger.isCompletionTransition(LearningStatus.IN_PROGRESS, LearningStatus.COMPLETED))
                .isTrue();
        assertThat(LearningProgressMerger.isCompletionTransition(LearningStatus.COMPLETED, LearningStatus.COMPLETED))
                .isFalse();
    }

    @Test
    void coursePercentShouldBeWeightedAverage() {
        assertThat(LearningProgressMerger.coursePercent(0, 3)).isZero();
        assertThat(LearningProgressMerger.coursePercent(150, 2)).isEqualTo(75);
        assertThat(LearningProgressMerger.coursePercent(300, 3)).isEqualTo(100);
        assertThat(LearningProgressMerger.coursePercent(100, 0)).isZero();
    }

    @Test
    void courseCompletionShouldRequireAllChapters() {
        assertThat(LearningProgressMerger.deriveCourseStatus(LearningStatus.IN_PROGRESS, 2, 3, 66))
                .isEqualTo(LearningStatus.IN_PROGRESS);
        assertThat(LearningProgressMerger.deriveCourseStatus(LearningStatus.IN_PROGRESS, 3, 3, 100))
                .isEqualTo(LearningStatus.COMPLETED);
        assertThat(LearningProgressMerger.deriveCourseStatus(LearningStatus.COMPLETED, 3, 4, 75))
                .isEqualTo(LearningStatus.COMPLETED);
    }

    @Test
    void nonTerminalStatusShouldNeverDeriveCompleted() {
        // MAJ-06：软删除后「剩余章节全部完成」也不得被统计/读路径推导为 COMPLETED
        assertThat(LearningProgressMerger.deriveNonTerminalStatus(100, 1))
                .isEqualTo(LearningStatus.IN_PROGRESS);
        assertThat(LearningProgressMerger.deriveNonTerminalStatus(0, 0))
                .isEqualTo(LearningStatus.NOT_STARTED);
        assertThat(LearningProgressMerger.deriveNonTerminalStatus(50, 0))
                .isEqualTo(LearningStatus.IN_PROGRESS);
    }

    @Test
    void outOfOrderReportsShouldConvergeToMax() {
        // 模拟乱序/重复上报：最终状态必须等于最大百分比（幂等，AC-L-04）
        Random random = new Random(42);
        List<Integer> reports = IntStream.range(0, 30).mapToObj(i -> random.nextInt(101)).toList();
        int persisted = 0;
        for (int report : reports) {
            persisted = LearningProgressMerger.mergedPercent(persisted, report);
        }
        assertThat(persisted).isEqualTo(reports.stream().mapToInt(Integer::intValue).max().orElse(0));
    }
}

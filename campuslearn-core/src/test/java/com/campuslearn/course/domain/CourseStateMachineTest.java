package com.campuslearn.course.domain;

import com.campuslearn.common.enums.CourseStatus;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 课程状态机：DRAFT → ON_SHELF ↔ OFF_SHELF（Implements.md §17.2）。
 */
class CourseStateMachineTest {

    @Test
    void allowedTransitions() {
        assertThat(CourseStateMachine.canTransit(CourseStatus.DRAFT, CourseStatus.ON_SHELF)).isTrue();
        assertThat(CourseStateMachine.canTransit(CourseStatus.ON_SHELF, CourseStatus.OFF_SHELF)).isTrue();
        assertThat(CourseStateMachine.canTransit(CourseStatus.OFF_SHELF, CourseStatus.ON_SHELF)).isTrue();
    }

    @Test
    void illegalTransitions() {
        assertThat(CourseStateMachine.canTransit(CourseStatus.DRAFT, CourseStatus.OFF_SHELF)).isFalse();
        assertThat(CourseStateMachine.canTransit(CourseStatus.ON_SHELF, CourseStatus.DRAFT)).isFalse();
        assertThat(CourseStateMachine.canTransit(CourseStatus.OFF_SHELF, CourseStatus.DRAFT)).isFalse();
        for (CourseStatus status : CourseStatus.values()) {
            assertThat(CourseStateMachine.canTransit(status, status)).isFalse();
        }
    }

    @Test
    void assertTransitShouldThrowBizException() {
        assertThatThrownBy(() -> CourseStateMachine.assertTransit(CourseStatus.DRAFT, CourseStatus.OFF_SHELF))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.ORDER_STATE_ILLEGAL));
    }
}

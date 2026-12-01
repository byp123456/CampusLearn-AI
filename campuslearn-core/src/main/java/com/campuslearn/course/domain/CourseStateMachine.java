package com.campuslearn.course.domain;

import com.campuslearn.common.enums.CourseStatus;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 课程状态机（Implements.md §17.2）：DRAFT → ON_SHELF ↔ OFF_SHELF。非法流转抛 4002。
 */
public final class CourseStateMachine {

    private static final Map<CourseStatus, Set<CourseStatus>> ALLOWED = new EnumMap<>(CourseStatus.class);

    static {
        ALLOWED.put(CourseStatus.DRAFT, EnumSet.of(CourseStatus.ON_SHELF));
        ALLOWED.put(CourseStatus.ON_SHELF, EnumSet.of(CourseStatus.OFF_SHELF));
        ALLOWED.put(CourseStatus.OFF_SHELF, EnumSet.of(CourseStatus.ON_SHELF));
    }

    private CourseStateMachine() {
    }

    public static boolean canTransit(CourseStatus from, CourseStatus to) {
        return from != null && to != null && ALLOWED.getOrDefault(from, Collections.emptySet()).contains(to);
    }

    public static void assertTransit(CourseStatus from, CourseStatus to) {
        if (!canTransit(from, to)) {
            throw new BizException(ErrorCode.ORDER_STATE_ILLEGAL,
                    "课程状态不允许从 " + from + " 变更为 " + to);
        }
    }
}

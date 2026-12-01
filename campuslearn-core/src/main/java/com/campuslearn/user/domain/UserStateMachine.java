package com.campuslearn.user.domain;

import com.campuslearn.common.enums.UserStatus;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 用户状态机：ACTIVE → FROZEN → ACTIVE；ACTIVE/FROZEN → CANCELLED（终态）。
 */
public final class UserStateMachine {

    private static final Map<UserStatus, Set<UserStatus>> ALLOWED = new EnumMap<>(UserStatus.class);

    static {
        ALLOWED.put(UserStatus.ACTIVE, EnumSet.of(UserStatus.FROZEN, UserStatus.CANCELLED));
        ALLOWED.put(UserStatus.FROZEN, EnumSet.of(UserStatus.ACTIVE, UserStatus.CANCELLED));
        ALLOWED.put(UserStatus.CANCELLED, EnumSet.noneOf(UserStatus.class));
    }

    private UserStateMachine() {
    }

    public static boolean canTransit(UserStatus from, UserStatus to) {
        return from != null && to != null && ALLOWED.getOrDefault(from, Collections.emptySet()).contains(to);
    }

    public static void assertTransit(UserStatus from, UserStatus to) {
        if (!canTransit(from, to)) {
            throw new BizException(ErrorCode.ORDER_STATE_ILLEGAL,
                    "用户状态不允许从 " + from + " 变更为 " + to);
        }
    }
}

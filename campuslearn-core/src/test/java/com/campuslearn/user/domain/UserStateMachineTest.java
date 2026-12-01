package com.campuslearn.user.domain;

import com.campuslearn.common.enums.UserStatus;
import com.campuslearn.common.exception.BizException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 用户状态机：ACTIVE → FROZEN → ACTIVE；ACTIVE/FROZEN → CANCELLED（终态）。
 */
class UserStateMachineTest {

    @Test
    void allowedTransitions() {
        assertThat(UserStateMachine.canTransit(UserStatus.ACTIVE, UserStatus.FROZEN)).isTrue();
        assertThat(UserStateMachine.canTransit(UserStatus.ACTIVE, UserStatus.CANCELLED)).isTrue();
        assertThat(UserStateMachine.canTransit(UserStatus.FROZEN, UserStatus.ACTIVE)).isTrue();
        assertThat(UserStateMachine.canTransit(UserStatus.FROZEN, UserStatus.CANCELLED)).isTrue();
    }

    @Test
    void cancelledIsTerminal() {
        for (UserStatus target : UserStatus.values()) {
            assertThat(UserStateMachine.canTransit(UserStatus.CANCELLED, target)).isFalse();
        }
    }

    @Test
    void assertTransitShouldThrowOnIllegalTransition() {
        assertThatThrownBy(() -> UserStateMachine.assertTransit(UserStatus.CANCELLED, UserStatus.ACTIVE))
                .isInstanceOf(BizException.class);
    }
}

package com.campuslearn.user.service;

import com.campuslearn.common.enums.Role;
import com.campuslearn.common.enums.UserStatus;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.user.converter.UserConverter;
import com.campuslearn.user.dto.UpdateProfileRequest;
import com.campuslearn.user.entity.User;
import com.campuslearn.common.security.SessionTokenService;
import com.campuslearn.user.mapper.UserMapper;
import com.campuslearn.user.vo.UserVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserMapper userMapper;
    @Mock
    private UserConverter userConverter;
    @Mock
    private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    @Mock
    private SessionTokenService sessionTokenService;

    private UserService userService;

    @BeforeEach
    void setUp() {
        userService = new UserService(userMapper, userConverter, passwordEncoder, sessionTokenService);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new UserPrincipal(10001L, Role.STUDENT),
                        "token", List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void currentUserProfileShouldReturnVO() {
        User user = user();
        UserVO vo = vo();
        when(userMapper.selectById(10001L)).thenReturn(user);
        when(userConverter.toVO(user)).thenReturn(vo);

        assertThat(userService.currentUserProfile()).isSameAs(vo);
    }

    @Test
    void currentUserProfileShouldReturn3001WhenMissing() {
        when(userMapper.selectById(10001L)).thenReturn(null);

        assertThatThrownBy(() -> userService.currentUserProfile())
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
    }

    @Test
    void updateProfileShouldNormalizeTagsAndReturnFreshVO() {
        User user = user();
        User fresh = user();
        fresh.setNickname("Alice2");
        when(userMapper.selectById(10001L)).thenReturn(user, fresh);
        when(userMapper.updateById(any(User.class))).thenReturn(1);
        when(userConverter.toVO(fresh)).thenReturn(vo());

        UserVO result = userService.updateProfile(new UpdateProfileRequest(
                "Alice2", null, null, List.of(" Java ", "JAVA", "AI"), null, null, null, null, 0));

        assertThat(result).isEqualTo(vo());
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).updateById(captor.capture());
        assertThat(captor.getValue().getNickname()).isEqualTo("Alice2");
        assertThat(captor.getValue().getInterestTags()).containsExactly("java", "ai");
    }

    @Test
    void updateProfileShouldReturn5001OnVersionConflict() {
        User user = user();
        when(userMapper.selectById(10001L)).thenReturn(user);
        when(userMapper.updateById(any(User.class))).thenReturn(0);

        assertThatThrownBy(() -> userService.updateProfile(new UpdateProfileRequest(
                "Alice2", null, null, null, null, null, null, null, 3)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION));
    }

    @Test
    void passwordChangeShouldRequireCurrentPassword() {
        User user = user();
        user.setPasswordHash("old-hash");
        when(userMapper.selectById(10001L)).thenReturn(user);
        when(passwordEncoder.matches("wrong", "old-hash")).thenReturn(false);

        assertThatThrownBy(() -> userService.updateProfile(new UpdateProfileRequest(
                null, null, null, null, null, null, "wrong", "NewPassw0rdA", 0)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.UNAUTHORIZED));
    }

    @Test
    void passwordChangeShouldRevokeAllSessions() {
        User user = user();
        user.setPasswordHash("old-hash");
        when(userMapper.selectById(10001L)).thenReturn(user);
        when(passwordEncoder.matches("Passw0rdA", "old-hash")).thenReturn(true);
        when(passwordEncoder.encode("NewPassw0rdA")).thenReturn("new-hash");
        when(userMapper.updateById(any(User.class))).thenReturn(1);
        when(userConverter.toVO(user)).thenReturn(vo());

        userService.updateProfile(new UpdateProfileRequest(
                null, null, null, null, null, null, "Passw0rdA", "NewPassw0rdA", 0));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).updateById(captor.capture());
        assertThat(captor.getValue().getPasswordHash()).isEqualTo("new-hash");
        assertThat(captor.getValue().getPasswordChangedAt()).isNotNull();
        verify(sessionTokenService).revokeAll(10001L);
    }

    @Test
    void duplicatedUsernameShouldBeRejected() {
        User user = user();
        user.setPasswordHash("old-hash");
        when(userMapper.selectById(10001L)).thenReturn(user);
        when(passwordEncoder.matches("Passw0rdA", "old-hash")).thenReturn(true);
        when(userMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> userService.updateProfile(new UpdateProfileRequest(
                null, null, null, null, "admin_dev", null, "Passw0rdA", null, 0)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.DUPLICATE_REQUEST));
    }

    private User user() {
        User user = new User();
        user.setId(10001L);
        user.setUsername("alice_1");
        user.setNickname("Alice");
        user.setRole(Role.STUDENT);
        user.setStatus(UserStatus.ACTIVE);
        user.setVersion(0);
        return user;
    }

    private UserVO vo() {
        return new UserVO(10001L, "alice_1", "Alice", null, "al***@example.com", null,
                "STUDENT", null, List.of("java", "ai"), "ACTIVE", OffsetDateTime.parse("2026-11-30T10:00:00+08:00"));
    }
}






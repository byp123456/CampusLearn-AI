package com.campuslearn.user.service;

import com.campuslearn.common.enums.Role;
import com.campuslearn.common.enums.UserStatus;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.ratelimit.RateLimitService;
import com.campuslearn.common.security.SessionTokenService;
import com.campuslearn.user.converter.UserConverter;
import com.campuslearn.user.dto.LoginRequest;
import com.campuslearn.user.dto.LoginResponse;
import com.campuslearn.user.dto.LoginUserVO;
import com.campuslearn.user.dto.RegisterRequest;
import com.campuslearn.user.entity.User;
import com.campuslearn.user.mapper.UserMapper;
import com.campuslearn.user.vo.UserVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserMapper userMapper;
    @Mock
    private SessionTokenService sessionTokenService;
    @Mock
    private UserConverter userConverter;
    @Mock
    private RateLimitService rateLimitService;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(10);
    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userMapper, passwordEncoder, sessionTokenService, userConverter, rateLimitService);
    }

    @Test
    void registerShouldHashPasswordAndDefaultFields() {
        when(userMapper.selectCount(any())).thenReturn(0L);
        UserVO vo = new UserVO(1L, "alice_1", "alice_1", null, "al***@example.com", null,
                "STUDENT", "计算机", List.of("java", "ai"), "ACTIVE", OffsetDateTime.now());
        when(userConverter.toVO(any(User.class))).thenReturn(vo);

        UserVO result = authService.register(new RegisterRequest(
                "alice_1", "alice@example.com", "Passw0rdA", null, "计算机",
                List.of(" Java ", "JAVA", "AI")));

        assertThat(result).isSameAs(vo);
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(captor.capture());
        User saved = captor.getValue();
        assertThat(saved.getPasswordHash()).isNotEqualTo("Passw0rdA");
        assertThat(passwordEncoder.matches("Passw0rdA", saved.getPasswordHash())).isTrue();
        assertThat(saved.getRole()).isEqualTo(Role.STUDENT);
        assertThat(saved.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(saved.getNickname()).isEqualTo("alice_1");
        assertThat(saved.getInterestTags()).containsExactly("java", "ai");
    }

    @Test
    void registerShouldRejectDuplicateUsernameOrEmail() {
        when(userMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> authService.register(new RegisterRequest(
                "alice_1", "alice@example.com", "Passw0rdA", null, null, null)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.DUPLICATE_REQUEST));
        verify(userMapper, never()).insert(any(User.class));
    }

    @Test
    void loginShouldCreateSessionOnSuccess() {
        User user = activeUser();
        when(userMapper.selectOne(any())).thenReturn(user);
        when(sessionTokenService.createSession(1L, "STUDENT", "ACTIVE")).thenReturn("token-123");
        when(sessionTokenService.ttl()).thenReturn(Duration.ofSeconds(7200));
        when(userConverter.toLoginUserVO(user)).thenReturn(new LoginUserVO(1L, "Alice", "STUDENT"));

        LoginResponse response = authService.login(new LoginRequest("alice_1", "Passw0rdA"));

        assertThat(response.token()).isEqualTo("token-123");
        assertThat(response.expiresIn()).isEqualTo(7200);
        assertThat(response.user().userId()).isEqualTo(1L);
    }

    @Test
    void loginShouldReturn2001OnWrongPassword() {
        when(userMapper.selectOne(any())).thenReturn(activeUser());

        assertThatThrownBy(() -> authService.login(new LoginRequest("alice_1", "WrongPass1")))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.UNAUTHORIZED));
    }

    @Test
    void loginShouldReturn2001WhenUserMissing() {
        when(userMapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> authService.login(new LoginRequest("nobody", "Passw0rdA")))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.UNAUTHORIZED));
    }

    @Test
    void loginShouldRejectFrozenUser() {
        User user = activeUser();
        user.setStatus(UserStatus.FROZEN);
        when(userMapper.selectOne(any())).thenReturn(user);

        assertThatThrownBy(() -> authService.login(new LoginRequest("alice_1", "Passw0rdA")))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.USER_FROZEN));
    }

    @Test
    void logoutShouldRevokeToken() {
        authService.logout("token-123");

        verify(sessionTokenService).revoke("token-123");
        verify(sessionTokenService, never()).createSession(anyLong(), anyString(), anyString());
    }

    private User activeUser() {
        User user = new User();
        user.setId(1L);
        user.setUsername("alice_1");
        user.setEmail("alice@example.com");
        user.setNickname("Alice");
        user.setPasswordHash(passwordEncoder.encode("Passw0rdA"));
        user.setRole(Role.STUDENT);
        user.setStatus(UserStatus.ACTIVE);
        return user;
    }
}


package com.campuslearn.user.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.common.audit.service.AuditCommand;
import com.campuslearn.common.audit.service.AuditService;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.enums.UserStatus;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.SessionTokenService;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.user.converter.UserConverter;
import com.campuslearn.user.dto.AdminUserRoleRequest;
import com.campuslearn.user.dto.AdminUserStatusRequest;
import com.campuslearn.user.entity.User;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserAdminServiceTest {

    @Mock
    private UserMapper userMapper;
    @Mock
    private UserConverter userConverter;
    @Mock
    private SessionTokenService sessionTokenService;
    @Mock
    private AuditService auditService;

    private UserAdminService userAdminService;

    @BeforeEach
    void setUp() {
        userAdminService = new UserAdminService(userMapper, userConverter, sessionTokenService, auditService);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new UserPrincipal(3L, Role.ADMIN), "token", List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void freezeShouldRevokeSessionsAndWriteAudit() {
        User user = user(10001L, UserStatus.ACTIVE);
        User frozen = user(10001L, UserStatus.FROZEN);
        when(userMapper.selectById(10001L)).thenReturn(user, frozen);
        when(userMapper.updateById(any(User.class))).thenReturn(1);
        when(userConverter.toVO(frozen)).thenReturn(vo(10001L));

        UserVO result = userAdminService.changeStatus(10001L,
                new AdminUserStatusRequest("FROZEN", "违规", true));

        assertThat(result).isNotNull();
        verify(sessionTokenService).revokeAll(10001L);
        ArgumentCaptor<AuditCommand> captor = ArgumentCaptor.forClass(AuditCommand.class);
        verify(auditService).record(captor.capture());
        AuditCommand command = captor.getValue();
        assertThat(command.actorId()).isEqualTo(3L);
        assertThat(command.actorRole()).isEqualTo("ADMIN");
        assertThat(command.action()).isEqualTo("USER_FREEZE");
        assertThat(command.before()).isEqualTo("ACTIVE");
        assertThat(command.after()).isEqualTo("FROZEN");
        assertThat(command.success()).isTrue();
    }

    @Test
    void activateShouldNotRevokeSessions() {
        User frozen = user(10001L, UserStatus.FROZEN);
        User active = user(10001L, UserStatus.ACTIVE);
        when(userMapper.selectById(10001L)).thenReturn(frozen, active);
        when(userMapper.updateById(any(User.class))).thenReturn(1);
        when(userConverter.toVO(active)).thenReturn(vo(10001L));

        userAdminService.changeStatus(10001L, new AdminUserStatusRequest("ACTIVE", null, true));

        verify(sessionTokenService, never()).revokeAll(any(Long.class));
        ArgumentCaptor<AuditCommand> captor = ArgumentCaptor.forClass(AuditCommand.class);
        verify(auditService).record(captor.capture());
        assertThat(captor.getValue().action()).isEqualTo("USER_ACTIVATE");
    }

    @Test
    void shouldRejectWhenNotConfirmed() {
        assertThatThrownBy(() -> userAdminService.changeStatus(10001L,
                new AdminUserStatusRequest("FROZEN", "x", false)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID));
        verifyNoInteractions(userMapper);
    }

    @Test
    void shouldRejectIllegalStateTransition() {
        when(userMapper.selectById(10001L)).thenReturn(user(10001L, UserStatus.CANCELLED));

        assertThatThrownBy(() -> userAdminService.changeStatus(10001L,
                new AdminUserStatusRequest("ACTIVE", null, true)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.ORDER_STATE_ILLEGAL));
        verify(userMapper, never()).updateById(any(User.class));
    }

    @Test
    void shouldReturn5001OnOptimisticLockConflict() {
        when(userMapper.selectById(10001L)).thenReturn(user(10001L, UserStatus.ACTIVE));
        when(userMapper.updateById(any(User.class))).thenReturn(0);

        assertThatThrownBy(() -> userAdminService.changeStatus(10001L,
                new AdminUserStatusRequest("FROZEN", null, true)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION));
        verify(sessionTokenService, never()).revokeAll(any(Long.class));
    }

    @Test
    void listUsersShouldRejectInvalidPageSize() {
        assertThatThrownBy(() -> userAdminService.listUsers(null, null, null, 1, 101))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PAGINATION_INVALID));
        verifyNoInteractions(userMapper);
    }

    @Test
    void listUsersShouldReturnPageResult() {
        User user = user(10001L, UserStatus.ACTIVE);
        Page<User> page = new Page<>(1, 10);
        page.setRecords(List.of(user));
        page.setTotal(1);
        when(userMapper.selectPage(any(), any())).thenReturn(page);
        when(userConverter.toVO(user)).thenReturn(vo(10001L));

        PageResult<UserVO> result = userAdminService.listUsers("alice", "STUDENT", "ACTIVE", 1, 10);

        assertThat(result.records()).hasSize(1);
        assertThat(result.total()).isEqualTo(1);
    }

    @Test
    void changeRoleShouldUpdateRevokeSessionsAndAudit() {
        User user = user(10001L, UserStatus.ACTIVE);
        when(userMapper.selectById(10001L)).thenReturn(user);
        when(userMapper.updateById(any(User.class))).thenReturn(1);
        when(userConverter.toVO(user)).thenReturn(vo(10001L));

        userAdminService.changeRole(10001L, new AdminUserRoleRequest("TEACHER", "e2e", true));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).updateById(captor.capture());
        assertThat(captor.getValue().getRole()).isEqualTo(Role.TEACHER);
        verify(sessionTokenService).revokeAll(10001L);
        ArgumentCaptor<AuditCommand> auditCaptor = ArgumentCaptor.forClass(AuditCommand.class);
        verify(auditService).record(auditCaptor.capture());
        assertThat(auditCaptor.getValue().action()).isEqualTo("USER_ROLE_CHANGE");
    }

    @Test
    void changeRoleShouldRejectSelf() {
        assertThatThrownBy(() -> userAdminService.changeRole(3L,
                new AdminUserRoleRequest("TEACHER", null, true)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        verifyNoInteractions(userMapper);
    }

    @Test
    void changeRoleShouldRequireConfirm() {
        assertThatThrownBy(() -> userAdminService.changeRole(10001L,
                new AdminUserRoleRequest("TEACHER", null, false)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID));
    }

    private User user(long id, UserStatus status) {
        User user = new User();
        user.setId(id);
        user.setUsername("alice");
        user.setStatus(status);
        user.setRole(Role.STUDENT);
        user.setVersion(0);
        return user;
    }

    private UserVO vo(long id) {
        return new UserVO(id, "alice", "Alice", null, "al***@example.com", null,
                "STUDENT", null, List.of(), "ACTIVE", OffsetDateTime.parse("2026-11-30T10:00:00+08:00"));
    }
}


package com.campuslearn.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campuslearn.common.api.PageGuard;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.common.audit.service.AuditCommand;
import com.campuslearn.common.audit.service.AuditService;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.enums.UserStatus;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.common.security.SessionTokenService;
import com.campuslearn.common.tx.AfterCommitRunner;
import com.campuslearn.user.converter.UserConverter;
import com.campuslearn.user.domain.UserStateMachine;
import com.campuslearn.user.dto.AdminUserStatusRequest;
import com.campuslearn.user.entity.User;
import com.campuslearn.user.mapper.UserMapper;
import com.campuslearn.user.vo.UserVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/**
 * 后台用户管理（Implements.md §3.6/§10.1，USER-04/ADMIN-01）：
 * 冻结/解冻/注销（二次确认 + 状态机 + 会话即时吊销 + 审计）、用户分页查询（脱敏）。
 */
@Service
public class UserAdminService {

    private final UserMapper userMapper;
    private final UserConverter userConverter;
    private final SessionTokenService sessionTokenService;
    private final AuditService auditService;

    public UserAdminService(UserMapper userMapper, UserConverter userConverter,
                            SessionTokenService sessionTokenService, AuditService auditService) {
        this.userMapper = userMapper;
        this.userConverter = userConverter;
        this.sessionTokenService = sessionTokenService;
        this.auditService = auditService;
    }

    /**
     * 变更用户状态：ACTIVE/FROZEN/CANCELLED，非法流转 4002；冻结/注销立即吊销全部会话。
     */
    @Transactional
    public UserVO changeStatus(long userId, AdminUserStatusRequest request) {
        if (!Boolean.TRUE.equals(request.confirm())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "高风险操作需二次确认（confirm=true）");
        }
        User user = requireUser(userId);
        UserStatus target = parseStatus(request.status());
        UserStateMachine.assertTransit(user.getStatus(), target);

        UserStatus before = user.getStatus();
        user.setStatus(target);
        int updated = userMapper.updateById(user);
        if (updated == 0) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "用户状态已被修改，请刷新后重试");
        }
        if (target != UserStatus.ACTIVE) {
            AfterCommitRunner.run(() -> sessionTokenService.revokeAll(userId));
        }
        String actorRole = CurrentUser.role().name();
        auditService.record(new AuditCommand(CurrentUser.id(), actorRole, actionFor(target), "USER",
                String.valueOf(userId), before.name(), target.name(), true));
        return userConverter.toVO(requireUser(userId));
    }

    /**
     * 用户分页查询（ADMIN）：支持关键字/角色/状态筛选，返回脱敏 VO。
     */
    public PageResult<UserVO> listUsers(String keyword, String role, String status, int page, int pageSize) {
        PageGuard.validate(page, pageSize);
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            String value = keyword.trim();
            wrapper.and(w -> w.like(User::getUsername, value)
                    .or().like(User::getNickname, value)
                    .or().like(User::getEmail, value));
        }
        if (role != null && !role.isBlank()) {
            wrapper.eq(User::getRole, parseRole(role));
        }
        if (status != null && !status.isBlank()) {
            wrapper.eq(User::getStatus, parseStatus(status));
        }
        wrapper.orderByDesc(User::getId);
        Page<User> result = userMapper.selectPage(new Page<>(page, pageSize), wrapper);
        return PageResult.from(result, userConverter::toVO);
    }

    /**
     * 修改用户角色（仅 ADMIN；不能改自己；ADMIN 角色仅 ADMIN 可授予；变更即吊销会话 + 审计）。
     */
    @Transactional
    public UserVO changeRole(long userId, com.campuslearn.user.dto.AdminUserRoleRequest request) {
        if (!Boolean.TRUE.equals(request.confirm())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "高风险操作需二次确认（confirm=true）");
        }
        if (CurrentUser.id() == userId) {
            throw new BizException(ErrorCode.FORBIDDEN, "不能修改自己的角色");
        }
        User user = requireUser(userId);
        Role target = parseRole(request.role());
        if (target == Role.GUEST || target == Role.INTERNAL) {
            throw new BizException(ErrorCode.PARAM_INVALID, "不允许分配该角色：" + request.role());
        }
        Role before = user.getRole();
        if (before == target) {
            return userConverter.toVO(user);
        }
        user.setRole(target);
        int updated = userMapper.updateById(user);
        if (updated == 0) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "用户角色已被修改，请刷新后重试");
        }
        AfterCommitRunner.run(() -> sessionTokenService.revokeAll(userId));
        auditService.record(new AuditCommand(CurrentUser.id(), CurrentUser.role().name(), "USER_ROLE_CHANGE",
                "USER", String.valueOf(userId), before.name(), target.name(), true));
        return userConverter.toVO(requireUser(userId));
    }

    private User requireUser(long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在");
        }
        return user;
    }

    private UserStatus parseStatus(String status) {
        try {
            return UserStatus.valueOf(status.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "非法的用户状态：" + status);
        }
    }

    private Role parseRole(String role) {
        try {
            return Role.valueOf(role.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "非法的角色：" + role);
        }
    }

    private String actionFor(UserStatus target) {
        return switch (target) {
            case ACTIVE -> "USER_ACTIVATE";
            case FROZEN -> "USER_FREEZE";
            case CANCELLED -> "USER_CANCEL";
        };
    }
}




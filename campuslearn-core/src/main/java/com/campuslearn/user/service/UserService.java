package com.campuslearn.user.service;

import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.common.security.SessionTokenService;
import com.campuslearn.common.tx.AfterCommitRunner;
import com.campuslearn.common.util.TagNormalizer;
import com.campuslearn.user.converter.UserConverter;
import com.campuslearn.user.dto.UpdateProfileRequest;
import com.campuslearn.user.entity.User;
import com.campuslearn.user.mapper.UserMapper;
import com.campuslearn.user.vo.UserVO;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 用户资料服务：查询/更新当前登录用户资料（乐观锁 version）。
 */
@Service
public class UserService {

    private final UserMapper userMapper;
    private final UserConverter userConverter;
    private final PasswordEncoder passwordEncoder;
    private final SessionTokenService sessionTokenService;

    public UserService(UserMapper userMapper, UserConverter userConverter,
                       PasswordEncoder passwordEncoder, SessionTokenService sessionTokenService) {
        this.userMapper = userMapper;
        this.userConverter = userConverter;
        this.passwordEncoder = passwordEncoder;
        this.sessionTokenService = sessionTokenService;
    }

    public UserVO currentUserProfile() {
        return userConverter.toVO(requireUser(CurrentUser.id()));
    }

    /**
     * 更新资料：只更新非 null 字段；version 冲突返回 5001。
     */
    @Transactional
    public UserVO updateProfile(UpdateProfileRequest request) {
        long userId = CurrentUser.id();
        User user = requireUser(userId);
        boolean passwordChanged = applyCredentials(user, request);
        if (request.nickname() != null) {
            user.setNickname(request.nickname());
        }
        if (request.avatarUrl() != null) {
            user.setAvatarUrl(request.avatarUrl());
        }
        if (request.major() != null) {
            user.setMajor(request.major());
        }
        if (request.interestTags() != null) {
            user.setInterestTags(TagNormalizer.normalize(request.interestTags()));
        }
        if (request.version() != null) {
            user.setVersion(request.version());
        }
        int updated = userMapper.updateById(user);
        if (updated == 0) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "资料已被修改，请刷新后重试");
        }
        if (passwordChanged) {
            // 修改密码后吊销全部会话，强制重新登录
            AfterCommitRunner.run(() -> sessionTokenService.revokeAll(userId));
        }
        return userConverter.toVO(requireUser(userId));
    }

    /**
     * 用户名/邮箱/密码修改：必须校验当前密码；用户名/邮箱唯一（4001）。
     *
     * @return 是否修改了密码
     */
    private boolean applyCredentials(User user, UpdateProfileRequest request) {
        boolean changingUsername = request.username() != null && !request.username().isBlank()
                && !request.username().equals(user.getUsername());
        boolean changingEmail = request.email() != null && !request.email().isBlank()
                && !request.email().equals(user.getEmail());
        boolean changingPassword = request.newPassword() != null && !request.newPassword().isBlank();
        if (!changingUsername && !changingEmail && !changingPassword) {
            return false;
        }
        if (request.currentPassword() == null
                || !passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "当前密码错误");
        }
        if (changingUsername) {
            Long count = userMapper.selectCount(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<User>()
                    .eq(User::getUsername, request.username()));
            if (count != null && count > 0) {
                throw new BizException(ErrorCode.DUPLICATE_REQUEST, "用户名已存在");
            }
            user.setUsername(request.username());
        }
        if (changingEmail) {
            Long count = userMapper.selectCount(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<User>()
                    .eq(User::getEmail, request.email()));
            if (count != null && count > 0) {
                throw new BizException(ErrorCode.DUPLICATE_REQUEST, "邮箱已存在");
            }
            user.setEmail(request.email());
        }
        if (changingPassword) {
            user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
            user.setPasswordChangedAt(java.time.LocalDateTime.now());
        }
        return changingPassword;
    }

    private User requireUser(long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在");
        }
        return user;
    }
}



package com.campuslearn.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.enums.UserStatus;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.ratelimit.RateLimitService;
import com.campuslearn.common.web.RequestInfo;
import com.campuslearn.common.security.SessionTokenService;
import com.campuslearn.common.util.TagNormalizer;
import com.campuslearn.user.converter.UserConverter;
import com.campuslearn.user.dto.LoginRequest;
import com.campuslearn.user.dto.LoginResponse;
import com.campuslearn.user.dto.RegisterRequest;
import com.campuslearn.user.entity.User;
import com.campuslearn.user.mapper.UserMapper;
import com.campuslearn.user.vo.UserVO;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 认证服务：注册 / 登录 / 登出。
 *
 * <p>事务只覆盖本地数据库写；Redis 会话在事务内创建（同一用户状态快照），无远程 RPC。
 */
@Service
public class AuthService {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final SessionTokenService sessionTokenService;
    private final UserConverter userConverter;
    private final RateLimitService rateLimitService;

    public AuthService(UserMapper userMapper,
                       PasswordEncoder passwordEncoder,
                       SessionTokenService sessionTokenService,
                       UserConverter userConverter,
                       RateLimitService rateLimitService) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.sessionTokenService = sessionTokenService;
        this.userConverter = userConverter;
        this.rateLimitService = rateLimitService;
    }

    /**
     * 注册：用户名/邮箱唯一；密码 BCrypt；角色默认 STUDENT。
     */
    @Transactional
    public UserVO register(RegisterRequest request) {
        rateLimitService.checkRegister(currentIp());
        Long existing = userMapper.selectCount(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, request.username())
                .or()
                .eq(User::getEmail, request.email()));
        if (existing != null && existing > 0) {
            throw new BizException(ErrorCode.DUPLICATE_REQUEST, "用户名或邮箱已存在");
        }
        User user = new User();
        user.setUsername(request.username());
        user.setEmail(request.email());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setNickname(request.nickname() == null || request.nickname().isBlank()
                ? request.username() : request.nickname());
        user.setMajor(request.major());
        user.setInterestTags(TagNormalizer.normalize(request.interestTags()));
        user.setRole(Role.STUDENT);
        user.setStatus(UserStatus.ACTIVE);
        user.setVersion(0);
        userMapper.insert(user);
        return userConverter.toVO(user);
    }

    /**
     * 登录：账号 = 用户名或邮箱；失败统一 401/2001 文案；冻结/注销 403/2003。
     */
    public LoginResponse login(LoginRequest request) {
        rateLimitService.checkLogin(currentIp(), request.account());
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, request.account())
                .or()
                .eq(User::getEmail, request.account())
                .last("LIMIT 1"));
        if (user == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "账号或密码错误");
        }
        if (user.getStatus() == UserStatus.FROZEN || user.getStatus() == UserStatus.CANCELLED) {
            throw new BizException(ErrorCode.USER_FROZEN);
        }
        String token = sessionTokenService.createSession(user.getId(), user.getRole().name(),
                user.getStatus().name());
        return new LoginResponse(token, sessionTokenService.ttl().toSeconds(),
                userConverter.toLoginUserVO(user));
    }

    /**
     * 登出：吊销当前 token。
     */
    public void logout(String token) {
        sessionTokenService.revoke(token);
    }

    /**
     * 限流维度用客户端 IP（无 Web 上下文时降级为 unknown）。
     */
    private String currentIp() {
        RequestInfo.IpAndUserAgent info = RequestInfo.current();
        return info == null ? RequestInfo.UNKNOWN_IP : info.ip();
    }
}



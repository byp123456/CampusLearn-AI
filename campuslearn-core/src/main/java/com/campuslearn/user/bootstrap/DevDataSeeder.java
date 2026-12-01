package com.campuslearn.user.bootstrap;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.enums.UserStatus;
import com.campuslearn.user.entity.User;
import com.campuslearn.user.mapper.UserMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 仅 {@code local} profile 生效的开发种子账号：教师 / 管理员。
 *
 * <p>安全约束（AGENTS.md §5.5 / RED-06）：
 * <ul>
 *   <li>教师/管理员**不允许自助注册**，只由后台或本地种子创建；</li>
 *   <li>密码从环境变量读取（{@code DEV_ADMIN_PASSWORD}/{@code DEV_TEACHER_PASSWORD}），
 *       禁止硬编码；未配置时跳过并告警，不阻断启动；</li>
 *   <li>生产 profile 不加载本类。</li>
 * </ul>
 */
@Slf4j
@Component
@Profile("local")
public class DevDataSeeder implements ApplicationRunner {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final Environment environment;

    public DevDataSeeder(UserMapper userMapper, PasswordEncoder passwordEncoder, Environment environment) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        seed("admin_dev", "admin_dev@example.com", Role.ADMIN,
                environment.getProperty("DEV_ADMIN_PASSWORD"));
        seed("teacher_dev", "teacher_dev@example.com", Role.TEACHER,
                environment.getProperty("DEV_TEACHER_PASSWORD"));
    }

    /**
     * 幂等：用户名已存在则跳过；密码环境变量缺失时跳过并告警。
     */
    void seed(String username, String email, Role role, String rawPassword) {
        if (rawPassword == null || rawPassword.isBlank()) {
            log.warn("[dev-seed] 未配置 {} 的开发密码，跳过创建 {}（仅 local 环境）",
                    role == Role.ADMIN ? "DEV_ADMIN_PASSWORD" : "DEV_TEACHER_PASSWORD", username);
            return;
        }
        Long existing = userMapper.selectCount(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, username));
        if (existing != null && existing > 0) {
            log.info("[dev-seed] 账号已存在，跳过：{}", username);
            return;
        }
        User user = new User();
        user.setUsername(username);
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setNickname(role == Role.ADMIN ? "系统管理员" : "演示教师");
        user.setRole(role);
        user.setStatus(UserStatus.ACTIVE);
        user.setVersion(0);
        userMapper.insert(user);
        log.info("[dev-seed] 已创建 {} 账号：{}（仅 local 环境，密码来自环境变量）", role, username);
    }
}

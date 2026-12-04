package com.campuslearn.user.service;

import com.campuslearn.user.api.UserProfileApi;
import com.campuslearn.user.entity.User;
import com.campuslearn.user.mapper.UserMapper;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * {@link UserProfileApi} 实现（M3 T3.1）：只读 {@code users} 的 {@code major}/{@code interest_tags}。
 *
 * <p>为什么实现在 user 模块内：{@code users} 属于用户模块私有表，按 AGENTS §3.1 只能由同模块
 * Service 访问；推荐模块只经 {@link UserProfileApi} 拿最小画像，不触碰 Entity/Mapper。
 */
@Service
public class UserProfileServiceImpl implements UserProfileApi {

    private final UserMapper userMapper;

    public UserProfileServiceImpl(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @Override
    public Optional<UserProfileSnapshot> profileOf(long userId) {
        if (userId <= 0) {
            return Optional.empty();
        }
        User user = userMapper.selectById(userId);
        if (user == null) {
            return Optional.empty();
        }
        return Optional.of(new UserProfileSnapshot(user.getId(), user.getMajor(), user.getInterestTags()));
    }
}

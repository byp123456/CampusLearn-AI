package com.campuslearn.user.service;

import com.campuslearn.user.api.UserQueryService;
import com.campuslearn.user.entity.User;
import com.campuslearn.user.mapper.UserMapper;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link UserQueryService} 实现：只做最小字段查询，供课程/订单模块展示用。
 */
@Service
public class UserQueryServiceImpl implements UserQueryService {

    private final UserMapper userMapper;

    public UserQueryServiceImpl(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @Override
    public Optional<String> nicknameOf(long userId) {
        User user = userMapper.selectById(userId);
        return user == null ? Optional.empty() : Optional.ofNullable(user.getNickname());
    }

    @Override
    public Optional<Long> userIdByUsername(String username) {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        User user = userMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<User>()
                .eq(User::getUsername, username)
                .last("LIMIT 1"));
        return user == null ? Optional.empty() : Optional.of(user.getId());
    }

    @Override
    public Map<Long, String> nicknamesOf(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Map.of();
        }
        List<User> users = userMapper.selectBatchIds(userIds);
        Map<Long, String> result = new HashMap<>();
        for (User user : users) {
            result.put(user.getId(), user.getNickname());
        }
        return result;
    }
}


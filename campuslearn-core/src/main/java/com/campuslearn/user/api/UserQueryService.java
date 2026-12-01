package com.campuslearn.user.api;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;

/**
 * 用户模块对外查询接口（模块间只能通过 Service 接口调用，AGENTS §3.1）。
 *
 * <p>返回的最小信息集，不暴露 Entity/Mapper。
 */
public interface UserQueryService {

    Optional<String> nicknameOf(long userId);

    /**
     * 批量查询昵称，避免循环 selectById（AGENTS §5.2）。
     */
    Map<Long, String> nicknamesOf(Collection<Long> userIds);

    /**
     * 按用户名查询用户 ID（供 dev 种子等场景定位账号）。
     */
    Optional<Long> userIdByUsername(String username);
}


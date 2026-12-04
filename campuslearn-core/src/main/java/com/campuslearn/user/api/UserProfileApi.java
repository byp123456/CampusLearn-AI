package com.campuslearn.user.api;

import java.util.List;
import java.util.Optional;

/**
 * 用户模块对外只读画像接口（M3 推荐使用，{@code docs/spec/M3-recommend.md} §4 / D-M3-01）。
 *
 * <p>边界（AGENTS §3.1）：推荐模块只能经本接口读取用户侧召回信号（{@code major}/{@code interestTags}），
 * <b>禁止</b>直接注入 user 模块的 Mapper/Entity；本接口只返回最小信息集，不暴露手机号/邮箱等敏感字段。
 */
public interface UserProfileApi {

    /**
     * 用户推荐画像快照；用户不存在返回 {@link Optional#empty()}（推荐按无标签处理，不 5xx）。
     *
     * @param userId 用户 ID
     */
    Optional<UserProfileSnapshot> profileOf(long userId);

    /**
     * 推荐可用的最小用户画像。
     *
     * @param userId       用户 ID
     * @param major        专业（可空；冷启动专业匹配用）
     * @param interestTags 兴趣标签（归一化小写；冷启动标签交并比用，永不为 null）
     */
    record UserProfileSnapshot(long userId, String major, List<String> interestTags) {

        public UserProfileSnapshot {
            interestTags = interestTags == null ? List.of() : List.copyOf(interestTags);
        }
    }
}

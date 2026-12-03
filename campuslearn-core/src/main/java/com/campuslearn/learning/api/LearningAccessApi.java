package com.campuslearn.learning.api;

import java.util.List;

/**
 * 学习模块对外只读权益视图（M2 T2.9 AI 答疑使用）：当前用户<b>已开通/已购</b>学习课程。
 *
 * <p>边界（AGENTS §3.1）：只暴露跨模块只读能力；AI 适配层不得直接依赖 learning 的 Mapper/Entity。
 * 语义：用户存在 {@code learning_enrollments} 档案即视为可访问（免费/购买权益在开通时已校验），
 * 返回课程 ID 按最近学习时间倒序（无最近学习记录按开通先后），最多 {@code limit} 条。
 */
public interface LearningAccessApi {

    /**
     * 用户可访问（已开通学习）的课程 ID 列表。
     *
     * @param userId 用户 ID
     * @param limit  最多返回条数（&gt;0；服务端另有硬上限，防止请求体膨胀）
     * @return 只读课程 ID 列表（可能为空，不返回 null）
     */
    List<Long> accessibleCourseIds(long userId, int limit);
}

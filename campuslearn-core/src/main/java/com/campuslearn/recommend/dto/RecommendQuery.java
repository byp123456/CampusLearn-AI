package com.campuslearn.recommend.dto;

import com.campuslearn.recommend.enums.RecommendScene;

/**
 * 推荐查询内部参数（Controller 从 query 参数构造，Service 只接收该对象）。
 *
 * @param scene    推荐场景（非空）
 * @param courseId 课程 ID（COURSE_DETAIL 必填；其他场景可空）
 * @param limit    期望条数（默认 5；&gt;10 由 Service 收敛为 10）
 */
public record RecommendQuery(RecommendScene scene, Long courseId, int limit) {
}

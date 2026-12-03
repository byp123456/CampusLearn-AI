package com.campuslearn.ai.rag.retrieval;

import java.util.List;

/**
 * 检索查询参数（T2.5 检索调试 / T2.6 答疑编排共用）。
 *
 * <p>课程范围：单课程（{@code course_id = ?}，§11.6 强制过滤）或多门可访问课程
 * （{@code course_id = ANY(?)}，§11.1 {@code accessibleCourseIds}）；范围在调用方确定，
 * 检索 SQL 不做跨课程回退。
 *
 * @param courseIds   检索课程范围（非空；多课程用于答疑 accessibleCourseIds）
 * @param query       用户检索文本（1–500，答疑 question 1–1000 由服务层校验）
 * @param topK        返回条数（1–20）
 * @param efSearch    HNSW {@code hnsw.ef_search}（1–1000），事务内 SET LOCAL
 * @param onShelfOnly 是否过滤下架课程 chunk（§11.7.2；答疑主链路恒为 true）
 */
public record RetrievalQuery(
        List<Long> courseIds,
        String query,
        int topK,
        int efSearch,
        boolean onShelfOnly) {

    public RetrievalQuery {
        courseIds = courseIds == null ? List.of() : List.copyOf(courseIds);
    }
}

package com.campuslearn.ai.rag.status;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 课程上架状态数据访问（{@code rag_course_status}，V3 迁移 / {@code Implements.md} §11.7.2）。
 *
 * <p>{@code course_id} 主键 + {@code ON CONFLICT DO UPDATE} 实现 upsert：同状态重复调用无副作用，
 * 重复/乱序调用以最后一次为准（LWW）。无记录默认上架由检索 SQL 的
 * {@code LEFT JOIN + COALESCE(on_shelf, TRUE)} 保证。
 */
@Repository
public class RagCourseStatusRepository {

    private final JdbcTemplate jdbcTemplate;

    public RagCourseStatusRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 写入/更新课程上架状态（幂等 upsert）。
     *
     * @return 影响行数（INSERT=1 / UPDATE=2，PG {@code ON CONFLICT DO UPDATE} 口径；不用于业务判断）
     */
    public int upsert(long courseId, boolean onShelf) {
        return jdbcTemplate.update("""
                INSERT INTO rag_course_status (course_id, on_shelf, updated_at)
                VALUES (?, ?, CURRENT_TIMESTAMP)
                ON CONFLICT (course_id)
                DO UPDATE SET on_shelf = EXCLUDED.on_shelf, updated_at = CURRENT_TIMESTAMP
                """, courseId, onShelf);
    }

    /** 查询当前上架标记（无记录返回 null，调用方按"默认上架"解释）。 */
    public Boolean findOnShelf(long courseId) {
        return jdbcTemplate.queryForObject(
                "SELECT on_shelf FROM rag_course_status WHERE course_id = ?",
                Boolean.class, courseId);
    }
}

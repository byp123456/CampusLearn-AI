package com.campuslearn.ai.rag.manage;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

/**
 * RAG 文档管理数据访问（{@code Implements.md} v1.4 §11.7.1：软删 + 删向量）。
 *
 * <p>口径：
 * <ul>
 *   <li>只把当前 {@code ACTIVE} 版本置 {@code DELETED}（同 documentId 正常至多一个 ACTIVE）；</li>
 *   <li>删除 {@code ACTIVE} 版本的全部 chunk；{@code SUPERSEDED} 旧版本及 chunk 保留供审计
 *       （契约「SUPERSEDED 旧版本审计数据不清理」）；</li>
 *   <li>重复删除/不存在 → 无行更新，调用方按幂等返回 {@code deleted=true}；</li>
 *   <li>检索 SQL 只查 {@code rag_documents.status='ACTIVE'}，故删除后立即不可命中（T+1min SLO 内）。</li>
 * </ul>
 *
 * <p>事务边界在调用方（{@link RagDocumentManageService}）：状态切换与 chunk 删除必须同一事务，
 * 避免「文档已 DELETED 但 chunk 残留」或反之。
 */
@Repository
public class RagDocumentManageRepository {

    private final JdbcTemplate jdbcTemplate;

    public RagDocumentManageRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 把该 documentId 的当前 ACTIVE 版本置为 DELETED（行锁随 UPDATE 持有至事务结束）。
     *
     * @return 被置为 DELETED 的 {@code rag_documents.id} 列表（已删除/不存在为空）
     */
    public List<Long> markActiveVersionsDeleted(long documentId, LocalDateTime deletedAt) {
        return jdbcTemplate.query("""
                UPDATE rag_documents
                   SET status = 'DELETED', updated_at = ?
                 WHERE document_id = ? AND status = 'ACTIVE'
                 RETURNING id
                """, (rs, rowNum) -> rs.getLong(1), deletedAt, documentId);
    }

    /**
     * 物理删除指定版本的 chunk（向量随行删除）。
     *
     * @param ragDocumentIds {@code rag_documents.id} 列表（非空）
     * @return 删除的 chunk 行数
     */
    public int deleteChunksOfVersions(List<Long> ragDocumentIds) {
        if (ragDocumentIds == null || ragDocumentIds.isEmpty()) {
            return 0;
        }
        return jdbcTemplate.update("""
                DELETE FROM rag_chunks WHERE rag_document_id = ANY(?)
                """, ps -> ps.setArray(1, ps.getConnection().createArrayOf(
                        "bigint", ragDocumentIds.toArray(new Long[0]))));
    }

    /**
     * 幂等重复删除时回显首次软删时间（无记录返回 null，由调用方回退当前时间）。
     */
    public LocalDateTime findLatestDeletedAt(long documentId) {
        return jdbcTemplate.queryForObject("""
                SELECT MAX(updated_at) FROM rag_documents WHERE document_id = ? AND status = 'DELETED'
                """, LocalDateTime.class, documentId);
    }
}

package com.campuslearn.common.enums;

import java.util.Locale;

/**
 * 业务侧课程文档的 RAG 生命周期状态（M2 T2.11，{@code Implements.md} §8.1–§8.4 / §11.4–§11.7）。
 *
 * <p>语义：
 * <ul>
 *   <li>{@link #NOT_INGESTED}：M1.6 存量预览文档，未进入 RAG 知识库（业务列表可展示，不参与检索）；</li>
 *   <li>{@link #PENDING}：业务已落库、内部入库调用尚未成功登记任务；</li>
 *   <li>{@link #PROCESSING}：内部已登记异步任务（{@code ingest_task_id} 非空）；</li>
 *   <li>{@link #SUCCESS} / {@link #FAILED}：任务终态（经 §11.5 任务状态查询回填）；</li>
 *   <li>{@link #DELETED}：业务软删（§8.4 删除，内部向量同步软删）。</li>
 * </ul>
 *
 * <p>列 {@code course_documents.rag_status} 存储枚举名（V10 迁移，默认 NOT_INGESTED）。
 */
public enum RagDocumentStatus {
    NOT_INGESTED,
    PENDING,
    PROCESSING,
    SUCCESS,
    FAILED,
    DELETED;

    /** 解析状态字符串（不区分大小写）；非法返回 null（供服务层映射 1001）。 */
    public static RagDocumentStatus parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}

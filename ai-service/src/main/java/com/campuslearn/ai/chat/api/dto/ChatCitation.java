package com.campuslearn.ai.chat.api.dto;

import java.math.BigDecimal;

/**
 * 答疑引用来源（{@code Implements.md} §6.1 citations[]）：
 * 只包含模型答案中真实引用（{@code [documentId#chunkNo]}）且属于本次检索结果的 chunk。
 *
 * @param documentId 业务侧文档 ID
 * @param chunkId    chunk ID
 * @param courseId   课程 ID
 * @param title      文档标题
 * @param similarity 余弦相似度（保留 4 位小数）
 * @param snippet    原文摘要（截断 ≤200 字符，避免整段回传前端）
 */
public record ChatCitation(
        long documentId,
        long chunkId,
        long courseId,
        String title,
        BigDecimal similarity,
        String snippet) {
}

package com.campuslearn.course.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.campuslearn.common.enums.RagDocumentStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 课程预览文档（表 {@code course_documents}）：M2 的 RAG 知识库直接复用。
 *
 * <p>M2 T2.11 扩展 RAG 元数据（V10 迁移）：{@code fileType/contentHash/ingestTaskId/ragStatus}
 * 与软删 {@code deleted/deletedAt}。内部契约 §11.4 的 documentId 即本表 {@code id}。
 */
@Getter
@Setter
@TableName("course_documents")
public class CourseDocument {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private Long fileId;

    private String title;

    private Integer sortOrder;

    private Boolean freePreview;

    /** RAG 文件类型（PDF/MARKDOWN/DOCX/PPTX/TXT）；M1.6 存量文档为 null。 */
    private String fileType;

    /** RAG 内容 sha256（64 位小写 hex，不带前缀）；幂等/版本键。 */
    private String contentHash;

    /** 最近一次 RAG 入库任务 ID（≤40）。 */
    private String ingestTaskId;

    /** RAG 生命周期状态（列默认 NOT_INGESTED）。 */
    private RagDocumentStatus ragStatus;

    /** 软删除标记（M2 RAG 管理删除；0=未删）。 */
    private Boolean deleted;

    /** 软删除时间。 */
    private LocalDateTime deletedAt;

    private Long uploaderId;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}

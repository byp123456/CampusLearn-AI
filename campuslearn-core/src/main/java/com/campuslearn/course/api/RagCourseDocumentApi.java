package com.campuslearn.course.api;

import com.campuslearn.common.api.PageResult;

import java.util.Optional;

/**
 * 课程文档 RAG 管理跨模块 API（M2 T2.11；AGENTS §3.1 模块间只经 Service 接口调用）。
 *
 * <p>由 ai 适配层（{@code com.campuslearn.ai}）调用：RAG 管理接口需要读写业务
 * {@code course_documents} 的 RAG 元数据，但<b>禁止跨模块直接注入 course Mapper/Entity</b>，
 * 因此统一收敛到本接口。内部契约 §11.4 的业务 documentId 即 {@code course_documents.id}。
 */
public interface RagCourseDocumentApi {

    /**
     * 校验课程存在并返回教师归属（不存在 → 3001）。
     */
    RagCourseInfo requireCourse(long courseId);

    /**
     * 按业务文档 ID 查询 RAG 元数据（含软删文档，供删除幂等/任务归属校验）；不存在返回 empty。
     */
    Optional<RagDocumentView> find(long documentId);

    /**
     * RAG 入库前置落库（事务内）：
     * <ul>
     *   <li>同 {@code (courseId,fileId)} 存在<b>未软删</b>行：幂等复用该 documentId，更新
     *       title/fileType/contentHash/status=PENDING 并清空 ingestTaskId；</li>
     *   <li>不存在，或仅存在<b>软删</b>行（DELETED）：<b>新增一条业务文档</b>（新 documentId），
     *       旧 DELETED 行保持不变（M2 G5 MAJ-02：ai-service 拒绝已 DELETED 的 documentId 重新登记，
     *       因此不得复活旧行复用 documentId）；</li>
     * </ul>
     *
     * @return 落库后的文档视图（documentId 供内部入库接口使用；删除后重入返回新 ID）
     */
    RagDocumentView prepareIngest(long courseId, long fileId, long uploaderId,
                                  String title, String fileType, String contentHash);

    /** 内部任务登记成功后回写 taskId + PROCESSING（幂等更新）。 */
    void markIngestStarted(long documentId, String ingestTaskId);

    /** 内部入库调用失败回写 FAILED（业务元数据保留，可重试；不产生 chunk/向量半数据）。 */
    void markIngestFailed(long documentId);

    /** 任务状态查询后回填业务侧最近已知状态（PROCESSING/SUCCESS/FAILED）。 */
    void updateIngestStatus(long documentId, String status, String ingestTaskId);

    /**
     * 软删业务文档（status=DELETED、deleted=1、deleted_at=now）；不存在 → 3001；已删除幂等返回。
     */
    RagDocumentView softDelete(long documentId);

    /**
     * 分页列 RAG 文档（不含软删）。
     *
     * @param courseId  课程过滤（可空）
     * @param status    RAG 状态过滤（可空；非法 → 1001）
     * @param teacherId 教师过滤（非空时只返回该教师所属课程文档，用于“教师仅本人课程”）
     */
    PageResult<RagDocumentView> page(Long courseId, String status, Long teacherId, int page, int pageSize);
}

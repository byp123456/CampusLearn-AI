package com.campuslearn.ai.service;

import com.campuslearn.ai.dto.RagIngestRequest;
import com.campuslearn.ai.dto.RagSearchRequest;
import com.campuslearn.ai.vo.RagDocumentDeleteVO;
import com.campuslearn.ai.vo.RagDocumentVO;
import com.campuslearn.ai.vo.RagIngestTaskVO;
import com.campuslearn.ai.vo.RagIngestVO;
import com.campuslearn.ai.vo.RagSearchResponseVO;
import com.campuslearn.common.api.PageResult;

/**
 * RAG 管理应用服务（{@code Implements.md} v1.4 §8.1–§8.5，M2 T2.11）：
 * 业务鉴权/归属/参数校验 → 事务内落业务元数据 → 事务外转发内部签名接口。
 */
public interface RagAdminService {

    /** 文档入库（202 + documentId/ingestTaskId/status）；校验课程归属/文件/类型/hash。 */
    RagIngestVO ingest(RagIngestRequest request);

    /** 转发内部入库任务状态（教师本人课程/运营/管理员）。 */
    RagIngestTaskVO taskStatus(String taskId);

    /** 分页列业务课程文档（教师仅本人课程；可按 courseId/status 过滤）。 */
    PageResult<RagDocumentVO> listDocuments(Long courseId, String status, int page, int pageSize);

    /** 软删业务文档 + 提交后同步内部软删/删向量（幂等；失败仅 warn 不阻塞）。 */
    RagDocumentDeleteVO deleteDocument(long documentId);

    /** 检索调试（OPERATOR/ADMIN）：转发内部 ragSearch，回显 courseId/onShelfOnly。 */
    RagSearchResponseVO search(RagSearchRequest request);
}

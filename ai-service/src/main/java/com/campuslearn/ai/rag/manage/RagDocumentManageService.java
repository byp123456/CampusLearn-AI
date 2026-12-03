package com.campuslearn.ai.rag.manage;

import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.common.time.IsoTimes;
import com.campuslearn.ai.rag.manage.api.dto.RagDocumentDeleteResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * RAG 文档管理应用服务（{@code Implements.md} v1.4 §11.7.1）：内部签名文档删除（软删 + 删向量）。
 *
 * <p>行为：
 * <ol>
 *   <li>参数防御性校验（documentId &gt; 0 → 否则 1001）；</li>
 *   <li>单事务内：ACTIVE 版本置 {@code DELETED} + 删除其 chunk；SUPERSEDED 旧版本保留审计；</li>
 *   <li>幂等：已删除/从未入库/重复调用一律 HTTP 200 + {@code deleted=true}，不重复报错；</li>
 *   <li>删除后检索 SQL（只查 ACTIVE）立即可见生效，满足 T+1min SLO（§17.4）。</li>
 * </ol>
 */
@Slf4j
@Service
public class RagDocumentManageService {

    private final RagDocumentManageRepository repository;

    public RagDocumentManageService(RagDocumentManageRepository repository) {
        this.repository = repository;
    }

    /**
     * 软删文档并删除当前 ACTIVE 版本的全部 chunk（幂等）。
     *
     * @throws BizException {@code 1001} documentId 非法
     */
    @Transactional
    public RagDocumentDeleteResponse delete(long documentId) {
        if (documentId <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "documentId 必须为正整数");
        }
        LocalDateTime now = LocalDateTime.now(IsoTimes.ZONE_SHANGHAI);
        List<Long> deletedVersions = repository.markActiveVersionsDeleted(documentId, now);
        LocalDateTime deletedAt = now;
        if (deletedVersions.isEmpty()) {
            // 幂等分支：文档已删除（回显首次软删时间）、从未入库或仅有 SUPERSEDED 旧版本
            LocalDateTime previous = repository.findLatestDeletedAt(documentId);
            if (previous != null) {
                deletedAt = previous;
            }
        } else {
            int chunks = repository.deleteChunksOfVersions(deletedVersions);
            log.info("rag document deleted documentId={} versions={} chunks={}",
                    documentId, deletedVersions, chunks);
        }
        return new RagDocumentDeleteResponse(documentId, true, IsoTimes.toIso(deletedAt));
    }
}

package com.campuslearn.ai.rag.search;

import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.rag.search.api.dto.RagSearchChunk;
import com.campuslearn.ai.rag.search.api.dto.RagSearchRequest;
import com.campuslearn.ai.rag.search.api.dto.RagSearchResponse;
import com.campuslearn.ai.support.RagDataFixtures;
import com.campuslearn.ai.support.RagTestBase;
import com.campuslearn.ai.support.TestEmbeddingModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.5 检索集成测试（真实 PG test 库 + 确定性 Fake EmbeddingModel，禁止 H2/外网）：
 * 相似度排序、课程过滤（不跨课程）、上架过滤（§11.7.2 口径）、ACTIVE 版本过滤、topK 限量、
 * 空结果、efSearch 事务内生效、embedding 失败映射 7003。
 */
class RagSearchIntegrationTest extends RagTestBase {

    private static final long COURSE_A = 20001L;
    private static final long COURSE_B = 20002L;
    private static final String QUESTION = "Spring Boot 自动配置原理";
    private static final String TRACE_ID = "trace-search-integration";

    @Autowired
    private RagSearchService ragSearchService;

    @Test
    @DisplayName("按 similarity 降序排序：命中 chunk 相似度 1.0000，其余按余弦值降序，4 位小数")
    void ranksChunksBySimilarityDescending() {
        float[] queryVector = TestEmbeddingModel.deterministicVector(QUESTION);
        long documentId = 910000001L;
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, documentId, COURSE_A, "Spring Boot 核心机制.pdf", "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE_A, 0, "完全匹配 chunk", queryVector);
        float[] otherOne = TestEmbeddingModel.deterministicVector("其它主题-一");
        float[] otherTwo = TestEmbeddingModel.deterministicVector("其它主题-二");
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE_A, 1, "其它 chunk 1", otherOne);
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE_A, 2, "其它 chunk 2", otherTwo);

        RagSearchResponse response = ragSearchService.search(
                new RagSearchRequest(COURSE_A, QUESTION, 3, null, true, TRACE_ID));

        List<RagSearchChunk> chunks = response.chunks();
        assertEquals(3, chunks.size());
        RagSearchChunk top = chunks.get(0);
        assertEquals(COURSE_A, top.courseId());
        assertEquals(documentId, top.documentId());
        assertEquals("Spring Boot 核心机制.pdf", top.title());
        assertEquals(0, top.chunkNo());
        assertEquals("完全匹配 chunk", top.content());
        assertTrue(top.chunkId() > 0);
        assertEquals(4, top.similarity().scale(), "similarity 必须保留 4 位小数");
        assertEquals(0, new BigDecimal("1.0000").compareTo(top.similarity()),
                "完全匹配向量相似度应为 1.0000，实际=" + top.similarity());

        for (int i = 1; i < chunks.size(); i++) {
            assertTrue(chunks.get(i - 1).similarity().compareTo(chunks.get(i).similarity()) >= 0,
                    "chunks 必须按 similarity 降序: " + chunks);
        }
        // 其余两个 chunk 的先后与本地余弦一致（检索 SQL ORDER BY embedding <=> 同一口径）
        List<Integer> actualOrder = chunks.stream().map(RagSearchChunk::chunkNo).toList();
        List<Integer> expectedOrder = new java.util.ArrayList<>(List.of(0));
        if (RagDataFixtures.cosine(otherOne, queryVector) >= RagDataFixtures.cosine(otherTwo, queryVector)) {
            expectedOrder.add(1);
            expectedOrder.add(2);
        } else {
            expectedOrder.add(2);
            expectedOrder.add(1);
        }
        assertEquals(expectedOrder, actualOrder);
    }

    @Test
    @DisplayName("topK 限量：缺省取配置 5；显式 topK=2 只返回 2 条")
    void topKLimitsResults() {
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, 910000010L, COURSE_A, "topK 测试文档", "ACTIVE");
        for (int i = 0; i < 7; i++) {
            RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE_A, i,
                    "topK chunk-" + i, TestEmbeddingModel.deterministicVector("topk-topic-" + i));
        }

        RagSearchResponse defaultLimit = ragSearchService.search(
                new RagSearchRequest(COURSE_A, "topK 查询", null, null, true, TRACE_ID));
        assertEquals(5, defaultLimit.chunks().size(), "topK 缺省应取 app.ai.rag.top-k=5");

        RagSearchResponse limited = ragSearchService.search(
                new RagSearchRequest(COURSE_A, "topK 查询", 2, null, true, TRACE_ID));
        assertEquals(2, limited.chunks().size());
    }

    @Test
    @DisplayName("courseId 强制过滤：不跨课程返回（两门课都有同主题 chunk）")
    void courseFilterDoesNotCrossCourses() {
        float[] queryVector = TestEmbeddingModel.deterministicVector(QUESTION);
        long docA = RagDataFixtures.insertDocument(jdbcTemplate, 910000021L, COURSE_A, "课程 A 文档", "ACTIVE");
        long docB = RagDataFixtures.insertDocument(jdbcTemplate, 910000022L, COURSE_B, "课程 B 文档", "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, docA, COURSE_A, 0, "课程 A 命中", queryVector);
        RagDataFixtures.insertChunk(jdbcTemplate, docB, COURSE_B, 0, "课程 B 命中", queryVector);

        RagSearchResponse onlyA = ragSearchService.search(
                new RagSearchRequest(COURSE_A, QUESTION, 5, null, true, TRACE_ID));
        assertFalse(onlyA.chunks().isEmpty());
        assertTrue(onlyA.chunks().stream().allMatch(chunk -> chunk.courseId() == COURSE_A),
                "只应返回课程 A 的 chunk: " + onlyA.chunks());

        RagSearchResponse onlyB = ragSearchService.search(
                new RagSearchRequest(COURSE_B, QUESTION, 5, null, true, TRACE_ID));
        assertFalse(onlyB.chunks().isEmpty());
        assertTrue(onlyB.chunks().stream().allMatch(chunk -> chunk.courseId() == COURSE_B),
                "只应返回课程 B 的 chunk: " + onlyB.chunks());
    }

    @Test
    @DisplayName("上架过滤：onShelfOnly=true 过滤 on_shelf=false；无状态记录默认视为上架")
    void onShelfFilterApplies() {
        float[] queryVector = TestEmbeddingModel.deterministicVector(QUESTION);
        long docA = RagDataFixtures.insertDocument(jdbcTemplate, 910000031L, COURSE_A, "上架课程文档", "ACTIVE");
        long docB = RagDataFixtures.insertDocument(jdbcTemplate, 910000032L, COURSE_B, "下架课程文档", "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, docA, COURSE_A, 0, "课程 A chunk", queryVector);
        RagDataFixtures.insertChunk(jdbcTemplate, docB, COURSE_B, 0, "课程 B chunk", queryVector);
        RagDataFixtures.insertCourseStatus(jdbcTemplate, COURSE_B, false);

        RagSearchResponse hidden = ragSearchService.search(
                new RagSearchRequest(COURSE_B, QUESTION, 5, null, true, TRACE_ID));
        assertTrue(hidden.chunks().isEmpty(), "onShelfOnly=true 必须过滤 on_shelf=false 课程");

        RagSearchResponse debugVisible = ragSearchService.search(
                new RagSearchRequest(COURSE_B, QUESTION, 5, null, false, TRACE_ID));
        assertEquals(1, debugVisible.chunks().size(), "onShelfOnly=false 时调试检索可返回下架课程");

        RagSearchResponse defaultOnShelf = ragSearchService.search(
                new RagSearchRequest(COURSE_B, "另一个问题", 5, null, null, TRACE_ID));
        assertTrue(defaultOnShelf.chunks().isEmpty(), "onShelfOnly 缺省=true，仍应过滤下架课程");

        // 课程 A 无 rag_course_status 记录 → LEFT JOIN + COALESCE 默认视为上架
        RagSearchResponse noStatusRow = ragSearchService.search(
                new RagSearchRequest(COURSE_A, QUESTION, 5, null, null, TRACE_ID));
        assertEquals(1, noStatusRow.chunks().size(), "无课程状态记录默认 on_shelf=true");
    }

    @Test
    @DisplayName("只检索 ACTIVE 文档版本：SUPERSEDED 版本 chunk 不返回（T2.4 版本化口径）")
    void onlyActiveDocumentVersionsAreSearchable() {
        float[] queryVector = TestEmbeddingModel.deterministicVector(QUESTION);
        long activeDoc = RagDataFixtures.insertDocument(jdbcTemplate, 910000041L, COURSE_A, "ACTIVE 文档", "ACTIVE");
        long supersededDoc = RagDataFixtures.insertDocument(
                jdbcTemplate, 910000042L, COURSE_A, "SUPERSEDED 文档", "SUPERSEDED");
        RagDataFixtures.insertChunk(jdbcTemplate, activeDoc, COURSE_A, 0, "ACTIVE chunk", queryVector);
        RagDataFixtures.insertChunk(jdbcTemplate, supersededDoc, COURSE_A, 0, "SUPERSEDED chunk", queryVector);

        RagSearchResponse response = ragSearchService.search(
                new RagSearchRequest(COURSE_A, QUESTION, 5, null, true, TRACE_ID));
        assertEquals(1, response.chunks().size(), "只应返回 ACTIVE 文档版本的 chunk");
        assertEquals(910000041L, response.chunks().get(0).documentId());
    }

    @Test
    @DisplayName("无命中返回空 chunks（code=0，非错误）")
    void emptyResultReturnsEmptyList() {
        RagSearchResponse response = ragSearchService.search(
                new RagSearchRequest(99999L, "没有内容的课程", 5, 40, true, TRACE_ID));
        assertNotNull(response.chunks());
        assertTrue(response.chunks().isEmpty());
    }

    @Test
    @Transactional
    @DisplayName("efSearch 在检索事务内 SET LOCAL 生效：显式值 100 / 缺省回退配置 40")
    void efSearchIsAppliedInsideRetrievalTransaction() {
        float[] queryVector = TestEmbeddingModel.deterministicVector(QUESTION);
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, 910000051L, COURSE_A, "efSearch 测试文档", "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE_A, 0, "efSearch chunk", queryVector);

        ragSearchService.search(new RagSearchRequest(COURSE_A, QUESTION, 1, 100, true, TRACE_ID));
        assertEquals(100, currentEfSearch(), "请求 efSearch=100 必须在同一事务/连接内 SET 生效");

        ragSearchService.search(new RagSearchRequest(COURSE_A, QUESTION, 1, null, true, TRACE_ID));
        assertEquals(40, currentEfSearch(), "efSearch 缺省应回退 app.ai.rag.ef-search=40");
    }

    @Test
    @DisplayName("embedding 依赖失败 → 7003（检索调试接口语义，调用方降级）")
    void embeddingFailureMapsToDependencyTimeout() {
        embeddingModel.failAlways(true);
        BizException exception = assertThrows(BizException.class, () -> ragSearchService.search(
                new RagSearchRequest(COURSE_A, QUESTION, 5, null, true, TRACE_ID)));
        assertEquals(ErrorCode.AI_DEPENDENCY_TIMEOUT.code(), exception.errorCode().code());
    }

    @Test
    @DisplayName("embedding 维度非 1024 → 7003（配置/模型问题按依赖失败处理）")
    void wrongEmbeddingDimensionsMapsToDependencyTimeout() {
        embeddingModel.wrongDimensions(true);
        BizException exception = assertThrows(BizException.class, () -> ragSearchService.search(
                new RagSearchRequest(COURSE_A, QUESTION, 5, null, true, TRACE_ID)));
        assertEquals(ErrorCode.AI_DEPENDENCY_TIMEOUT.code(), exception.errorCode().code());
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private int currentEfSearch() {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT current_setting('hnsw.ef_search')::int", Integer.class);
        assertNotNull(value);
        return value;
    }
}

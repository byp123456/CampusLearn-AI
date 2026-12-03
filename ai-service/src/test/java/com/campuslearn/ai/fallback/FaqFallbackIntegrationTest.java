package com.campuslearn.ai.fallback;

import com.campuslearn.ai.support.ChatTestBase;
import com.campuslearn.ai.support.RagDataFixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.6/T2.12 前置 FAQ 兜底查询集成测试（真实 PG test 库）：
 * 仅 enabled=true；课程级优先、不足再全局回退；最多 limit 条（配置默认 3）；按 id ASC。
 */
class FaqFallbackIntegrationTest extends ChatTestBase {

    private static final long COURSE_A = 20001L;
    private static final long COURSE_B = 20002L;

    @Autowired
    private FaqFallbackService faqFallbackService;

    @Test
    @DisplayName("课程级 FAQ 优先，不足 limit 时回退全局；按 id ASC")
    void courseLevelFirstThenGlobalFill() {
        long courseFaq1 = RagDataFixtures.insertFaq(jdbcTemplate, COURSE_A, "课程问题1", "课程回答1", true);
        long globalFaq = RagDataFixtures.insertFaq(jdbcTemplate, null, "全局问题1", "全局回答1", true);
        long courseFaq2 = RagDataFixtures.insertFaq(jdbcTemplate, COURSE_A, "课程问题2", "课程回答2", true);

        List<FaqEntry> faqs = faqFallbackService.findFallbackFaqs(List.of(COURSE_A));

        assertEquals(3, faqs.size());
        assertEquals(List.of(courseFaq1, courseFaq2, globalFaq),
                faqs.stream().map(FaqEntry::faqId).toList());
        assertEquals("课程问题1", faqs.get(0).question());
    }

    @Test
    @DisplayName("课程级 FAQ 已满 limit：不再混入全局 FAQ（课程优先硬边界）")
    void courseLevelFillsLimitWithoutGlobal() {
        for (int i = 1; i <= 4; i++) {
            RagDataFixtures.insertFaq(jdbcTemplate, COURSE_A, "课程问题" + i, "课程回答" + i, true);
        }
        RagDataFixtures.insertFaq(jdbcTemplate, null, "全局问题", "全局回答", true);

        List<FaqEntry> faqs = faqFallbackService.findFallbackFaqs(List.of(COURSE_A));

        assertEquals(3, faqs.size(), "limit 默认 3（app.ai.fallback.faq-limit）");
        assertTrue(faqs.stream().allMatch(faq -> Long.valueOf(COURSE_A).equals(faq.courseId())),
                "limit 已满时不得混入全局 FAQ: " + faqs);
    }

    @Test
    @DisplayName("无课程范围（空列表）→ 只返回全局 FAQ")
    void emptyScopeReturnsGlobalOnly() {
        long globalFaq = RagDataFixtures.insertFaq(jdbcTemplate, null, "全局问题", "全局回答", true);
        RagDataFixtures.insertFaq(jdbcTemplate, COURSE_A, "课程问题", "课程回答", true);

        List<FaqEntry> faqs = faqFallbackService.findFallbackFaqs(List.of());

        assertEquals(1, faqs.size());
        assertEquals(globalFaq, faqs.get(0).faqId());
        assertEquals(null, faqs.get(0).courseId());
    }

    @Test
    @DisplayName("多可访问课程范围：只取范围内课程级 FAQ（按 id ASC）再回退全局")
    void multiCourseScopeFiltersByAccessibleCourses() {
        long faqA = RagDataFixtures.insertFaq(jdbcTemplate, COURSE_A, "A 问题", "A 回答", true);
        RagDataFixtures.insertFaq(jdbcTemplate, 29999L, "越权课程问题", "越权课程回答", true);
        long globalFaq = RagDataFixtures.insertFaq(jdbcTemplate, null, "全局问题", "全局回答", true);

        List<FaqEntry> faqs = faqFallbackService.findFallbackFaqs(List.of(COURSE_A, COURSE_B));

        assertEquals(List.of(faqA, globalFaq), faqs.stream().map(FaqEntry::faqId).toList(),
                "只返回可访问课程级 FAQ + 全局 FAQ: " + faqs);
        assertTrue(faqs.stream().noneMatch(faq -> Long.valueOf(29999L).equals(faq.courseId())));
    }

    @Test
    @DisplayName("enabled=false 不参与兜底")
    void disabledFaqExcluded() {
        RagDataFixtures.insertFaq(jdbcTemplate, COURSE_A, "禁用问题", "禁用回答", false);
        long enabled = RagDataFixtures.insertFaq(jdbcTemplate, COURSE_A, "启用问题", "启用回答", true);

        List<FaqEntry> faqs = faqFallbackService.findFallbackFaqs(List.of(COURSE_A));

        assertEquals(List.of(enabled), faqs.stream().map(FaqEntry::faqId).toList());
    }

    @Test
    @DisplayName("全局 FAQ 超过 limit → 只返回前 limit 条（id ASC）")
    void globalFaqRespectsLimit() {
        long first = RagDataFixtures.insertFaq(jdbcTemplate, null, "全局问题1", "全局回答1", true);
        RagDataFixtures.insertFaq(jdbcTemplate, null, "全局问题2", "全局回答2", true);
        RagDataFixtures.insertFaq(jdbcTemplate, null, "全局问题3", "全局回答3", true);
        RagDataFixtures.insertFaq(jdbcTemplate, null, "全局问题4", "全局回答4", true);

        List<FaqEntry> faqs = faqFallbackService.findFallbackFaqs(List.of());

        assertEquals(3, faqs.size());
        assertEquals(first, faqs.get(0).faqId());
        assertEquals(List.of(first, first + 1, first + 2), faqs.stream().map(FaqEntry::faqId).toList());
    }
}

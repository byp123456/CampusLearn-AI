package com.campuslearn.ai.faq;

import com.campuslearn.ai.config.InternalSignProperties;
import com.campuslearn.ai.support.RagTestBase;
import com.campuslearn.ai.support.SignedMockMvc;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T2.12 内部 FAQ 接口契约/集成测试（MockMvc + 真实内部签名过滤器/Redis nonce + 真实 PG test 库）：
 * {@code GET/POST/PUT/DELETE /internal/v1/faq}（Implements.md v1.4 §11.8）。
 *
 * <p>覆盖：新增（默认 enabled=true）/兜底查询（课程级优先→全局、仅 enabled、limit）/运营分页查询
 * （过滤/分页字段/id DESC）/更新（含 3001）/删除（3001 幂等语义）/参数 1001/深翻页 1002/签名 2010。
 */
@AutoConfigureMockMvc
class FaqApiContractTest extends RagTestBase {

    private static final String PATH = "/internal/v1/faq";
    private static final long COURSE_ID = 20001L;
    private static final String TRACE_ID = "trace-faq-contract";
    private static final String ISO_PATTERN =
            "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?\\+08:00$";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private InternalSignProperties signProperties;
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("新增 FAQ：200 + {faqId,enabled,updatedAt}；enabled 缺省 true；写库成功")
    void createFaqReturnsContractFields() throws Exception {
        long faqId = createFaq(body("Spring 事务传播级别有哪些", "见课程第一章", COURSE_ID, null));

        assertEquals(1, countRows("SELECT COUNT(*) FROM faq_entries WHERE id = ?", faqId));
        assertEquals("Spring 事务传播级别有哪些",
                jdbcTemplate.queryForObject("SELECT question FROM faq_entries WHERE id = ?", String.class, faqId));
    }

    @Test
    @DisplayName("兜底查询：仅 enabled=true；课程级优先（id ASC）→ 全局回退；limit 生效；不传 courseId 只返回全局")
    void fallbackQueryPrefersCourseAndRespectsLimit() throws Exception {
        long courseFaq1 = createFaq(body("课程问题1", "课程回答1", COURSE_ID, true));
        long globalFaq = createFaq(body("全局问题", "全局回答", null, true));
        long courseFaq2 = createFaq(body("课程问题2", "课程回答2", COURSE_ID, true));
        createFaq(body("禁用问题", "禁用回答", COURSE_ID, false));

        mockMvc.perform(SignedMockMvc.signedGet(signProperties, PATH,
                        "courseId=" + COURSE_ID + "&limit=10", TRACE_ID + "-fallback"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Trace-Id", TRACE_ID + "-fallback"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.faqs.length()").value(3))
                .andExpect(jsonPath("$.data.faqs[0].faqId").value(courseFaq1))
                .andExpect(jsonPath("$.data.faqs[1].faqId").value(courseFaq2))
                .andExpect(jsonPath("$.data.faqs[2].faqId").value(globalFaq))
                .andExpect(jsonPath("$.data.faqs[0].enabled").value(true))
                .andExpect(jsonPath("$.data.faqs[0].courseId").value(COURSE_ID))
                .andExpect(jsonPath("$.data.faqs[2].courseId").value(nullValue()))
                .andExpect(jsonPath("$.data.faqs[0].createdAt", matchesPattern(ISO_PATTERN)))
                .andExpect(jsonPath("$.data.page").doesNotExist())
                .andExpect(jsonPath("$.data.total").doesNotExist());

        // limit=2：课程级优先填满，不混入全局
        mockMvc.perform(SignedMockMvc.signedGet(signProperties, PATH,
                        "courseId=" + COURSE_ID + "&limit=2", TRACE_ID + "-limit"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.faqs.length()").value(2))
                .andExpect(jsonPath("$.data.faqs[0].faqId").value(courseFaq1))
                .andExpect(jsonPath("$.data.faqs[1].faqId").value(courseFaq2));

        // 不传 courseId：只返回全局
        mockMvc.perform(SignedMockMvc.signedGet(signProperties, PATH, "limit=10", TRACE_ID + "-global"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.faqs.length()").value(1))
                .andExpect(jsonPath("$.data.faqs[0].faqId").value(globalFaq));
    }

    @Test
    @DisplayName("运营分页查询：page/pageSize/total/totalPages；courseId/enabled 过滤；id DESC；不回退全局")
    void managementQueryReturnsPageFieldsAndFilters() throws Exception {
        long courseFaq1 = createFaq(body("课程问题1", "课程回答1", COURSE_ID, true));
        createFaq(body("全局问题", "全局回答", null, true));
        long disabledFaq = createFaq(body("禁用问题", "禁用回答", COURSE_ID, false));

        mockMvc.perform(SignedMockMvc.signedGet(signProperties, PATH,
                        "page=1&pageSize=10&courseId=" + COURSE_ID + "&enabled=false", TRACE_ID + "-manage"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.faqs.length()").value(1))
                .andExpect(jsonPath("$.data.faqs[0].faqId").value(disabledFaq))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.pageSize").value(10))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.totalPages").value(1));

        // 无过滤：全部 4 条（含禁用项/全局），id DESC 稳定分页
        mockMvc.perform(SignedMockMvc.signedGet(signProperties, PATH,
                        "page=1&pageSize=10", TRACE_ID + "-manage-all"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.faqs.length()").value(3))
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.faqs[0].faqId").value(disabledFaq))
                .andExpect(jsonPath("$.data.faqs[2].faqId").value(courseFaq1));
    }

    @Test
    @DisplayName("更新 FAQ：200 + {faqId,updatedAt}；GET 可见新值；不存在 → 404/3001")
    void updateFaqOverwritesFieldsAndRejectsMissing() throws Exception {
        long faqId = createFaq(body("旧问题", "旧回答", COURSE_ID, true));

        signedPut(faqId, updateBody("新问题", "新回答", null, false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.faqId").value(faqId))
                .andExpect(jsonPath("$.data.updatedAt", matchesPattern(ISO_PATTERN)));

        mockMvc.perform(SignedMockMvc.signedGet(signProperties, PATH,
                        "page=1&pageSize=10&enabled=false", TRACE_ID + "-after-update"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.faqs[0].question").value("新问题"))
                .andExpect(jsonPath("$.data.faqs[0].answer").value("新回答"))
                .andExpect(jsonPath("$.data.faqs[0].courseId").value(nullValue()))
                .andExpect(jsonPath("$.data.faqs[0].enabled").value(false));

        signedPut(999_999_999L, updateBody("问题", "回答", COURSE_ID, true))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001));
    }

    @Test
    @DisplayName("删除 FAQ：200 + {faqId,deleted:true}；物理删除；重复删除 → 404/3001")
    void deleteFaqRemovesRowAndSecondDeleteReturns3001() throws Exception {
        long faqId = createFaq(body("待删问题", "待删回答", COURSE_ID, true));

        mockMvc.perform(SignedMockMvc.signedDelete(signProperties, PATH + "/" + faqId, TRACE_ID + "-del"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.faqId").value(faqId))
                .andExpect(jsonPath("$.data.deleted").value(true));
        assertEquals(0, countRows("SELECT COUNT(*) FROM faq_entries WHERE id = ?", faqId));

        mockMvc.perform(SignedMockMvc.signedDelete(signProperties, PATH + "/" + faqId, TRACE_ID + "-del2"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001));
    }

    @Test
    @DisplayName("新增/更新参数校验失败 → 400 + 1001（question/answer 超长、courseId 非法、缺 traceId、缺 enabled）")
    void invalidWriteParametersReturn1001() throws Exception {
        assertCreateInvalid(withField(body("问题", "回答", COURSE_ID, null), "question", ""));
        assertCreateInvalid(withField(body("问题", "回答", COURSE_ID, null), "question", "x".repeat(501)));
        assertCreateInvalid(withField(body("问题", "回答", COURSE_ID, null), "answer", "x".repeat(2001)));
        assertCreateInvalid(withField(body("问题", "回答", COURSE_ID, null), "courseId", 0));
        assertCreateInvalid(withField(body("问题", "回答", COURSE_ID, null), "traceId", null));

        Map<String, Object> missingEnabled = updateBody("问题", "回答", COURSE_ID, true);
        missingEnabled.remove("enabled");
        mockMvc.perform(SignedMockMvc.signedPut(signProperties, PATH + "/1",
                        objectMapper.writeValueAsBytes(missingEnabled), TRACE_ID + "-put-invalid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    @DisplayName("查询参数校验失败 → 1001（courseId/limit/pageSize）；深翻页 → 1002")
    void invalidQueryParameters() throws Exception {
        assertQueryInvalid("courseId=0", 1001);
        assertQueryInvalid("limit=0", 1001);
        assertQueryInvalid("limit=11", 1001);
        assertQueryInvalid("page=1&pageSize=101", 1001);
        assertQueryInvalid("page=0&pageSize=10", 1001);
        assertQueryInvalid("page=101&pageSize=100", 1002);
    }

    @Test
    @DisplayName("内部签名缺失 → 401 + 2010（GET 无 body）")
    void unsignedRequestReturns2010() throws Exception {
        mockMvc.perform(get(PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2010));
    }

    // ------------------------------------------------------------------ helpers

    private long createFaq(Map<String, Object> body) throws Exception {
        String response = mockMvc.perform(SignedMockMvc.signedPost(signProperties, PATH,
                        objectMapper.writeValueAsBytes(body), TRACE_ID + "-create"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Trace-Id", TRACE_ID + "-create"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.faqId").isNumber())
                .andExpect(jsonPath("$.data.enabled").isBoolean())
                .andExpect(jsonPath("$.data.updatedAt", matchesPattern(ISO_PATTERN)))
                .andReturn().getResponse().getContentAsString();
        JsonNode data = objectMapper.readTree(response).path("data");
        return data.path("faqId").asLong();
    }

    private org.springframework.test.web.servlet.ResultActions signedPut(long faqId, Map<String, Object> body)
            throws Exception {
        return mockMvc.perform(SignedMockMvc.signedPut(signProperties, PATH + "/" + faqId,
                objectMapper.writeValueAsBytes(body), TRACE_ID + "-put"));
    }

    private Map<String, Object> body(String question, String answer, Long courseId, Boolean enabled) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("question", question);
        body.put("answer", answer);
        if (courseId != null) {
            body.put("courseId", courseId);
        }
        if (enabled != null) {
            body.put("enabled", enabled);
        }
        body.put("traceId", TRACE_ID + "-create");
        return body;
    }

    private Map<String, Object> updateBody(String question, String answer, Long courseId, boolean enabled) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("question", question);
        body.put("answer", answer);
        body.put("courseId", courseId);
        body.put("enabled", enabled);
        body.put("traceId", TRACE_ID + "-put");
        return body;
    }

    private Map<String, Object> withField(Map<String, Object> body, String field, Object value) {
        if (value == null) {
            body.remove(field);
        } else {
            body.put(field, value);
        }
        return body;
    }

    private void assertCreateInvalid(Map<String, Object> body) throws Exception {
        mockMvc.perform(SignedMockMvc.signedPost(signProperties, PATH,
                        objectMapper.writeValueAsBytes(body), TRACE_ID + "-invalid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    private void assertQueryInvalid(String rawQuery, int expectedCode) throws Exception {
        MvcResult result = mockMvc.perform(SignedMockMvc.signedGet(signProperties, PATH,
                        rawQuery, TRACE_ID + "-q-invalid"))
                .andExpect(status().isBadRequest())
                .andReturn();
        JsonNode node = objectMapper.readTree(result.getResponse().getContentAsString());
        assertEquals(expectedCode, node.path("code").asInt(), "rawQuery=" + rawQuery + " body=" + node);
    }
}

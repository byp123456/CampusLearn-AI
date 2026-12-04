package com.campuslearn.ai.client;

import com.campuslearn.ai.config.InternalAiProperties;
import com.campuslearn.ai.dto.RecommendRerankCommand;
import com.campuslearn.ai.dto.RecommendRerankResult;
import com.campuslearn.common.trace.TraceContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 业务侧推荐重排内部客户端契约测试（M3 T3.6，{@code Implements.md} v1.5 §11.2）。
 *
 * <p>用 {@link MockRestServiceServer} 捕获真实 RestClient 出站请求，断言：
 * <ul>
 *   <li>路径 {@code /internal/v1/recommend/rerank}、POST、四个 {@code X-Internal-*} 签名头 + {@code X-Trace-Id}；</li>
 *   <li>body 含 traceId/userId/scene/candidates(courseId/title/score/ruleReason)；</li>
 *   <li>响应 data 解析 ranking/explanation/fallback。</li>
 * </ul>
 */
class RecommendRerankClientTest {

    private static final String SECRET = "unit-test-secret";
    private static final String CALLER = "business-monolith";
    private static final String BASE_URL = "http://ai-service.test:8081";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private MockRestServiceServer server;
    private InternalAiClient client;

    @BeforeEach
    void setUp() {
        TraceContext.clear();
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        InternalAiProperties properties = new InternalAiProperties(
                BASE_URL, 2000, 5000, CALLER,
                new InternalAiProperties.InternalSign(SECRET, ""));
        client = new InternalAiClientImpl(
                builder.build(), new InternalSigner(SECRET, "", CALLER), objectMapper, properties);
    }

    @AfterEach
    void tearDown() {
        TraceContext.clear();
    }

    @Test
    @DisplayName("recommendRerank：POST /internal/v1/recommend/rerank + 内部签名头 + body 字段 + 响应解析")
    void recommendRerank_signsAndParses() {
        TraceContext.set("trace-rerank-0001");
        RecommendRerankCommand command = new RecommendRerankCommand(10001L, "HOME", List.of(
                new RecommendRerankCommand.Candidate(20001L, "Java 实战",
                        new BigDecimal("0.76"), "与你关注的标签「java」匹配"),
                new RecommendRerankCommand.Candidate(20002L, "MySQL 性能",
                        new BigDecimal("0.60"), "热门课程")));

        server.expect(requestTo(BASE_URL + "/internal/v1/recommend/rerank"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(header(InternalSigner.HEADER_SIGN,
                        org.hamcrest.Matchers.matchesPattern("[0-9a-f]{64}")))
                .andExpect(header(InternalSigner.HEADER_TIMESTAMP,
                        org.hamcrest.Matchers.matchesPattern("\\d+")))
                .andExpect(header(InternalSigner.HEADER_NONCE,
                        org.hamcrest.Matchers.matchesPattern("[0-9a-fA-F-]{36}")))
                .andExpect(header(InternalSigner.HEADER_CALLER, CALLER))
                .andExpect(header(TraceContext.HEADER, "trace-rerank-0001"))
                .andExpect(request -> {
                    JsonNode body = objectMapper.readTree(
                            ((org.springframework.mock.http.client.MockClientHttpRequest) request)
                                    .getBodyAsString());
                    assertThat(body.path("traceId").asText()).isEqualTo("trace-rerank-0001");
                    assertThat(body.path("userId").asLong()).isEqualTo(10001L);
                    assertThat(body.path("scene").asText()).isEqualTo("HOME");
                    assertThat(body.path("candidates")).hasSize(2);
                    assertThat(body.path("candidates").get(0).path("courseId").asLong()).isEqualTo(20001L);
                    assertThat(body.path("candidates").get(0).path("title").asText()).isEqualTo("Java 实战");
                    assertThat(body.path("candidates").get(0).path("score").asDouble()).isEqualTo(0.76d);
                    assertThat(body.path("candidates").get(0).path("ruleReason").asText()).contains("java");
                })
                .andRespond(withSuccess("""
                        {"code":0,"message":"OK","traceId":"trace-rerank-0001",
                         "data":{"ranking":[20002,20001],"explanation":"按热门排序","fallback":false}}
                        """, MediaType.APPLICATION_JSON));

        RecommendRerankResult result = client.recommendRerank(command);

        assertThat(result.ranking()).containsExactly(20002L, 20001L);
        assertThat(result.explanation()).isEqualTo("按热门排序");
        assertThat(result.fallback()).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("recommendRerank：ai-service 兜底响应（fallback=true/explanation=null）可解析")
    void recommendRerank_parsesFallback() {
        TraceContext.set("trace-rerank-0002");
        server.expect(requestTo(BASE_URL + "/internal/v1/recommend/rerank"))
                .andRespond(withSuccess("""
                        {"code":0,"message":"OK","traceId":"trace-rerank-0002",
                         "data":{"ranking":[20001],"explanation":null,"fallback":true}}
                        """, MediaType.APPLICATION_JSON));

        RecommendRerankResult result = client.recommendRerank(new RecommendRerankCommand(
                10001L, "LEARNING", List.of(new RecommendRerankCommand.Candidate(
                20001L, "Java 实战", new BigDecimal("0.76"), "标签匹配"))));

        assertThat(result.fallback()).isTrue();
        assertThat(result.explanation()).isNull();
        assertThat(result.ranking()).containsExactly(20001L);
        server.verify();
    }
}

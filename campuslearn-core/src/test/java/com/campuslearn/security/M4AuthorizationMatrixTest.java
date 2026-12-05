package com.campuslearn.security;

import com.campuslearn.ai.service.AiChatService;
import com.campuslearn.ai.service.AiQualityAdminService;
import com.campuslearn.ai.service.FaqAdminService;
import com.campuslearn.ai.service.RagAdminService;
import com.campuslearn.common.ratelimit.RateLimitService;
import com.campuslearn.common.security.SessionInfo;
import com.campuslearn.common.security.SessionTokenService;
import com.campuslearn.recommend.service.RecommendEventService;
import com.campuslearn.recommend.service.RecommendService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * M4 T4.4 越权矩阵回归（{@code docs/spec/M4-hardening.md} §5.2；{@code Implements.md} v1.5.2 §15）。
 *
 * <p>覆盖 M2/M3 新增公网接口 × 5 种身份（匿名/STUDENT/TEACHER/OPERATOR/ADMIN）：
 * <ul>
 *   <li><b>AI 答疑</b> {@code POST /api/v1/ai/chat}：匿名 401；登录角色 200（§15 AI 答疑 = 登录用户）；</li>
 *   <li><b>RAG 管理</b>：文档列表 {@code GET /admin/rag/documents} = TEACHER/OPERATOR/ADMIN（教师仅本人课程
 *       由 Service 归属校验保证）；检索调试 {@code POST /admin/rag/search} = OPERATOR/ADMIN（TEACHER 403）；</li>
 *   <li><b>FAQ 管理</b> {@code /admin/ai/faq}：仅 OPERATOR/ADMIN（TEACHER/STUDENT 403）；</li>
 *   <li><b>质量台</b> {@code /admin/ai/quality/*}：仅 OPERATOR/ADMIN；</li>
 *   <li><b>推荐</b> {@code GET /recommendations} 与 <b>埋点</b> {@code POST /recommendations/events}：
 *       匿名 401，登录用户 200。</li>
 * </ul>
 *
 * <p>测试用 mock 依赖（不真调 ai-service、不落业务数据）：真实安全链（关闭 test permitAll）+
 * Mock 的 {@link SessionTokenService} 提供 Bearer 会话；Service 层 mock 隔离业务，使断言聚焦鉴权矩阵。
 * 同时断言：2xx 时对应 Service 恰被调用一次，401/403 时零调用（权限在安全链/Controller 即被拒绝）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.test.security.permit-all=false",
        "app.learning.profile-replay-initial-ms=3600000"
})
class M4AuthorizationMatrixTest {

    private static final String STUDENT_TOKEN = "matrix-student-token";
    private static final String TEACHER_TOKEN = "matrix-teacher-token";
    private static final String OPERATOR_TOKEN = "matrix-operator-token";
    private static final String ADMIN_TOKEN = "matrix-admin-token";

    private static final long STUDENT_ID = 91_001L;
    private static final long TEACHER_ID = 91_002L;
    private static final long OPERATOR_ID = 91_003L;
    private static final long ADMIN_ID = 91_004L;

    private static final String AI_CHAT = "AI_CHAT";
    private static final String RAG_DOCUMENTS = "RAG_DOCUMENTS";
    private static final String RAG_SEARCH = "RAG_SEARCH";
    private static final String FAQ_LIST = "FAQ_LIST";
    private static final String FAQ_CREATE = "FAQ_CREATE";
    private static final String QUALITY_LOW_CONFIDENCE = "QUALITY_LOW_CONFIDENCE";
    private static final String QUALITY_METRICS = "QUALITY_METRICS";
    private static final String RECOMMEND = "RECOMMEND";
    private static final String RECOMMEND_EVENTS = "RECOMMEND_EVENTS";

    private static final Set<Role> ALL_LOGGED_IN = EnumSet.of(Role.STUDENT, Role.TEACHER,
            Role.OPERATOR, Role.ADMIN);
    private static final Set<Role> OPERATOR_AND_ADMIN = EnumSet.of(Role.OPERATOR, Role.ADMIN);
    private static final Set<Role> RAG_MANAGERS = EnumSet.of(Role.TEACHER, Role.OPERATOR, Role.ADMIN);

    @Autowired
    private MockMvc mockMvc;
    @MockBean
    private SessionTokenService sessionTokenService;
    @MockBean
    private RateLimitService rateLimitService;
    @MockBean
    private AiChatService aiChatService;
    @MockBean
    private RagAdminService ragAdminService;
    @MockBean
    private FaqAdminService faqAdminService;
    @MockBean
    private AiQualityAdminService aiQualityAdminService;
    @MockBean
    private RecommendService recommendService;
    @MockBean
    private RecommendEventService recommendEventService;

    @BeforeEach
    void setUp() {
        when(sessionTokenService.getSession(STUDENT_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(STUDENT_ID, "STUDENT", "ACTIVE")));
        when(sessionTokenService.getSession(TEACHER_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(TEACHER_ID, "TEACHER", "ACTIVE")));
        when(sessionTokenService.getSession(OPERATOR_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(OPERATOR_ID, "OPERATOR", "ACTIVE")));
        when(sessionTokenService.getSession(ADMIN_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(ADMIN_ID, "ADMIN", "ACTIVE")));
    }

    private enum Role {
        ANONYMOUS(null),
        STUDENT(STUDENT_TOKEN),
        TEACHER(TEACHER_TOKEN),
        OPERATOR(OPERATOR_TOKEN),
        ADMIN(ADMIN_TOKEN);

        private final String token;

        Role(String token) {
            this.token = token;
        }
    }

    /** 单条矩阵用例：接口 + 允许的角色集合 + 成功时应命中的 Service mock bean 名。 */
    private record MatrixCase(String name, HttpMethod method, String path, List<String> params,
                              String body, Set<Role> allowedRoles, String expectedServiceBean) {
    }

    private static List<MatrixCase> matrixCases() {
        List<MatrixCase> cases = new ArrayList<>();

        // 1) AI 答疑：登录用户全部允许（§15），匿名 401
        cases.add(new MatrixCase(AI_CHAT, HttpMethod.POST, "/api/v1/ai/chat", List.of(),
                "{\"question\":\"矩阵测试问题\"}", ALL_LOGGED_IN, "aiChatService"));

        // 2) RAG 文档列表：TEACHER/OPERATOR/ADMIN（教师本人课程范围由 Service 归属校验）
        cases.add(new MatrixCase(RAG_DOCUMENTS, HttpMethod.GET, "/api/v1/admin/rag/documents", List.of(),
                null, RAG_MANAGERS, "ragAdminService"));

        // 3) RAG 检索调试：仅 OPERATOR/ADMIN（TEACHER 403）
        cases.add(new MatrixCase(RAG_SEARCH, HttpMethod.POST, "/api/v1/admin/rag/search", List.of(),
                "{\"courseId\":1,\"query\":\"矩阵检索\"}", OPERATOR_AND_ADMIN, "ragAdminService"));

        // 4) FAQ 管理：仅 OPERATOR/ADMIN
        cases.add(new MatrixCase(FAQ_LIST, HttpMethod.GET, "/api/v1/admin/ai/faq", List.of(),
                null, OPERATOR_AND_ADMIN, "faqAdminService"));
        cases.add(new MatrixCase(FAQ_CREATE, HttpMethod.POST, "/api/v1/admin/ai/faq", List.of(),
                "{\"question\":\"矩阵FAQ问题\",\"answer\":\"矩阵FAQ回答\"}",
                OPERATOR_AND_ADMIN, "faqAdminService"));

        // 5) 质量台：仅 OPERATOR/ADMIN
        cases.add(new MatrixCase(QUALITY_LOW_CONFIDENCE, HttpMethod.GET,
                "/api/v1/admin/ai/quality/low-confidence", List.of(), null,
                OPERATOR_AND_ADMIN, "aiQualityAdminService"));
        cases.add(new MatrixCase(QUALITY_METRICS, HttpMethod.GET,
                "/api/v1/admin/ai/quality/metrics", List.of(), null,
                OPERATOR_AND_ADMIN, "aiQualityAdminService"));

        // 6) 推荐 / 埋点：登录用户全部允许，匿名 401
        cases.add(new MatrixCase(RECOMMEND, HttpMethod.GET, "/api/v1/recommendations",
                List.of("scene", "HOME"), null, ALL_LOGGED_IN, "recommendService"));
        cases.add(new MatrixCase(RECOMMEND_EVENTS, HttpMethod.POST, "/api/v1/recommendations/events",
                List.of(), "{\"events\":[{\"eventId\":\"matrix-evt-1\",\"courseId\":1,"
                + "\"event\":\"EXPOSURE\",\"scene\":\"HOME\"}]}", ALL_LOGGED_IN, "recommendEventService"));
        return cases;
    }

    private static Stream<Arguments> roleMatrix() {
        List<Arguments> arguments = new ArrayList<>();
        for (MatrixCase matrixCase : matrixCases()) {
            for (Role role : Role.values()) {
                boolean allowed = matrixCase.allowedRoles().contains(role);
                int expectedStatus;
                int expectedCode;
                boolean serviceShouldBeCalled;
                if (role == Role.ANONYMOUS) {
                    expectedStatus = 401;
                    expectedCode = 2001;
                    serviceShouldBeCalled = false;
                } else if (allowed) {
                    // FAQ 新增对外 201，其余成功为 200
                    expectedStatus = FAQ_CREATE.equals(matrixCase.name()) ? 201 : 200;
                    expectedCode = 0;
                    serviceShouldBeCalled = true;
                } else {
                    expectedStatus = 403;
                    expectedCode = 2002;
                    serviceShouldBeCalled = false;
                }
                arguments.add(Arguments.of(matrixCase.name(), matrixCase.method(), matrixCase.path(),
                        matrixCase.params(), matrixCase.body(), role, expectedStatus, expectedCode,
                        serviceShouldBeCalled, matrixCase.expectedServiceBean()));
            }
        }
        return arguments.stream();
    }

    @ParameterizedTest(name = "{0} as {5} → {6}/{7}")
    @MethodSource("roleMatrix")
    @DisplayName("M2/M3 新接口 × 角色越权矩阵：401/403/2xx + Service 调用计数")
    void newApisShouldEnforceRoleMatrix(String caseName, HttpMethod method, String path, List<String> params,
                                        String body, Role role, int expectedStatus, int expectedCode,
                                        boolean serviceShouldBeCalled, String serviceBeanName) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, path);
        for (int i = 0; i < params.size(); i += 2) {
            request.param(params.get(i), params.get(i + 1));
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        if (role.token != null) {
            request.header("Authorization", "Bearer " + role.token);
        }

        ResultActions resultActions = mockMvc.perform(request)
                .andExpect(status().is(expectedStatus))
                .andExpect(jsonPath("$.code").value(expectedCode));
        if (expectedStatus >= 400) {
            resultActions.andExpect(jsonPath("$.message").isNotEmpty());
        }

        Object serviceMock = serviceMock(serviceBeanName);
        int invocations = Mockito.mockingDetails(serviceMock).getInvocations().size();
        assertThat(invocations)
                .as("%s as %s: service %s invocation count", caseName, role, serviceBeanName)
                .isEqualTo(serviceShouldBeCalled ? 1 : 0);
    }

    /** 端点 → 其依赖的 Service mock（@MockBean 按实现类命名，不能按接口名 getBean）。 */
    private Object serviceMock(String serviceKey) {
        return switch (serviceKey) {
            case "aiChatService" -> aiChatService;
            case "ragAdminService" -> ragAdminService;
            case "faqAdminService" -> faqAdminService;
            case "aiQualityAdminService" -> aiQualityAdminService;
            case "recommendEventService" -> recommendEventService;
            default -> recommendService;
        };
    }
}


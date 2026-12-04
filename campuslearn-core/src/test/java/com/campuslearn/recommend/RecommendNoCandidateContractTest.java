package com.campuslearn.recommend;

import com.campuslearn.common.security.SessionInfo;
import com.campuslearn.common.security.SessionTokenService;
import com.campuslearn.course.api.CourseRecommendApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 推荐无候选契约测试（M3 T3.4 / AC-M3-03）：候选查询返回空 → HTTP 200 + items 空数组 + fallback=true，
 * <b>不 5xx</b>。用 Mock 隔离候选查询（测试库有历史数据，无法可靠构造“全库无候选”）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.test.security.permit-all=false"
})
class RecommendNoCandidateContractTest {

    private static final String TOKEN = "m3-rec-nocand-token";
    private static final String AUTH = "Bearer " + TOKEN;

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private SessionTokenService sessionTokenService;
    @MockBean
    private CourseRecommendApi courseRecommendApi;

    @BeforeEach
    void setUp() {
        when(sessionTokenService.getSession(TOKEN))
                .thenReturn(Optional.of(new SessionInfo(10001L, "STUDENT", "ACTIVE")));
        when(courseRecommendApi.onShelfCandidates(anyCollection(), anyInt())).thenReturn(java.util.List.of());
    }

    @Test
    @DisplayName("无候选：200 + items=[] + fallback=true + explainAvailable=false，不 5xx")
    void noCandidatesReturnsEmptyArray() throws Exception {
        mockMvc.perform(get("/api/v1/recommendations")
                        .header("Authorization", AUTH)
                        .param("scene", "HOME")
                        .param("limit", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.items").isArray())
                .andExpect(jsonPath("$.data.items.length()").value(0))
                .andExpect(jsonPath("$.data.fallback").value(true))
                .andExpect(jsonPath("$.data.explainAvailable").value(false));
    }
}

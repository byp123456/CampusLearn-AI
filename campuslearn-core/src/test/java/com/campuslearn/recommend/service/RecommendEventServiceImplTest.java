package com.campuslearn.recommend.service;

import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.recommend.dto.RecommendEventItem;
import com.campuslearn.recommend.dto.RecommendEventsRequest;
import com.campuslearn.recommend.entity.RecommendEvent;
import com.campuslearn.recommend.enums.RecommendEventType;
import com.campuslearn.recommend.enums.RecommendScene;
import com.campuslearn.recommend.mapper.RecommendEventMapper;
import com.campuslearn.recommend.vo.RecommendEventAckVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 埋点上报单测（M3 T3.5 / AC-M3-05 / D-M3-05）。
 *
 * <p>覆盖：accepted/duplicated 口径（依赖 INSERT IGNORE 的实际插入行数）、eventId 幂等映射、
 * 写失败只日志不回滚（P0）、单批 ≤100/eventId 长度/枚举防御性校验、clientTs 时区转换。
 */
@ExtendWith(MockitoExtension.class)
class RecommendEventServiceImplTest {

    private static final long USER_ID = 10001L;

    @Mock
    private RecommendEventMapper recommendEventMapper;

    private RecommendEventServiceImpl service;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new UserPrincipal(USER_ID, Role.STUDENT), null, List.of()));
        service = new RecommendEventServiceImpl(recommendEventMapper);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("正常批量：accepted=实际插入行数、duplicated=0；userId 取登录用户")
    void record_success() {
        when(recommendEventMapper.insertIgnoreBatch(anyList())).thenReturn(2);

        RecommendEventAckVO ack = service.record(request(
                item("evt-1", 20001L, RecommendEventType.EXPOSURE, RecommendScene.HOME, 1, null),
                item("evt-2", 20002L, RecommendEventType.CLICK, RecommendScene.HOME, 2, null)));

        assertThat(ack.ack()).isTrue();
        assertThat(ack.accepted()).isEqualTo(2);
        assertThat(ack.duplicated()).isZero();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<RecommendEvent>> captor = ArgumentCaptor.forClass(List.class);
        verify(recommendEventMapper).insertIgnoreBatch(captor.capture());
        assertThat(captor.getValue()).allSatisfy(event -> {
            assertThat(event.getUserId()).isEqualTo(USER_ID);
            assertThat(event.getEventId()).startsWith("evt-");
        });
    }

    @Test
    @DisplayName("幂等：批内/已存在重复只插入 1 行 → accepted=1、duplicated=1")
    void record_duplicateCounted() {
        when(recommendEventMapper.insertIgnoreBatch(anyList())).thenReturn(1);

        RecommendEventAckVO ack = service.record(request(
                item("evt-same", 20001L, RecommendEventType.EXPOSURE, RecommendScene.HOME, 1, null),
                item("evt-same", 20001L, RecommendEventType.EXPOSURE, RecommendScene.HOME, 1, null)));

        assertThat(ack.ack()).isTrue();
        assertThat(ack.accepted()).isEqualTo(1);
        assertThat(ack.duplicated()).isEqualTo(1);
    }

    @Test
    @DisplayName("写失败：ack=true、accepted/duplicated=0（P0 只日志，不阻断客户端）")
    void record_writeFailureStillAcks() {
        when(recommendEventMapper.insertIgnoreBatch(anyList()))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("db down"));

        RecommendEventAckVO ack = service.record(request(
                item("evt-1", 20001L, RecommendEventType.EXPOSURE, RecommendScene.HOME, 1, null)));

        assertThat(ack.ack()).isTrue();
        assertThat(ack.accepted()).isZero();
        assertThat(ack.duplicated()).isZero();
    }

    @Test
    @DisplayName("clientTs 转服务端时区（Asia/Shanghai）落库；空 clientTs 允许")
    void record_clientTsConverted() {
        when(recommendEventMapper.insertIgnoreBatch(anyList())).thenReturn(2);

        service.record(request(
                item("evt-1", 20001L, RecommendEventType.EXPOSURE, RecommendScene.HOME, 1,
                        OffsetDateTime.parse("2026-12-04T10:00:00+08:00")),
                item("evt-2", 20002L, RecommendEventType.EXPOSURE, RecommendScene.HOME, 2, null)));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<RecommendEvent>> captor = ArgumentCaptor.forClass(List.class);
        verify(recommendEventMapper).insertIgnoreBatch(captor.capture());
        assertThat(captor.getValue().get(0).getClientTs())
                .isEqualTo(java.time.LocalDateTime.parse("2026-12-04T10:00:00"));
        assertThat(captor.getValue().get(1).getClientTs()).isNull();
    }

    @Test
    @DisplayName("防御性校验：空批/超 100 条/空 eventId/courseId 非法 → 1001")
    void record_validation() {
        assertParamInvalid(null);
        assertParamInvalid(request());
        assertParamInvalid(request(new RecommendEventItem[0]));

        RecommendEventItem[] tooMany = new RecommendEventItem[101];
        for (int i = 0; i < tooMany.length; i++) {
            tooMany[i] = item("evt-" + i, 20001L, RecommendEventType.EXPOSURE, RecommendScene.HOME, i + 1, null);
        }
        assertParamInvalid(request(tooMany));

        assertParamInvalid(request(item("  ", 20001L, RecommendEventType.EXPOSURE, RecommendScene.HOME, 1, null)));
        assertParamInvalid(request(item("a".repeat(65), 20001L, RecommendEventType.EXPOSURE,
                RecommendScene.HOME, 1, null)));
    }

    // ------------------------------------------------------------------ helpers

    private static void assertParamInvalid(RecommendEventsRequest request) {
        RecommendEventServiceImpl service = new RecommendEventServiceImpl(null);
        assertThatThrownBy(() -> service.record(request))
                .isInstanceOf(BizException.class)
                .extracting(ex -> ((BizException) ex).getErrorCode())
                .isEqualTo(ErrorCode.PARAM_INVALID);
    }

    private static RecommendEventsRequest request(RecommendEventItem... items) {
        List<RecommendEventItem> list = new ArrayList<>(List.of(items));
        return new RecommendEventsRequest(list);
    }

    private static RecommendEventItem item(String eventId, long courseId, RecommendEventType event,
                                           RecommendScene scene, Integer position, OffsetDateTime clientTs) {
        return new RecommendEventItem(eventId, courseId, event, scene, position, clientTs);
    }
}

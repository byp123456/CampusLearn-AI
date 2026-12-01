package com.campuslearn.order.service;

import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.idempotency.service.IdempotencyGuard;
import com.campuslearn.common.idempotency.service.IdempotencyService;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.course.api.CoursePurchaseInfo;
import com.campuslearn.course.api.CourseQueryApi;
import com.campuslearn.order.dto.CreateOrderRequest;
import com.campuslearn.order.entity.Order;
import com.campuslearn.order.vo.OrderDetailVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderCreateServiceTest {

    private static final String KEY = "idem-key-001";

    @Mock
    private OrderTxService orderTxService;
    @Mock
    private CourseQueryApi courseQueryApi;
    @Mock
    private OrderQueryService orderQueryService;
    @Mock
    private IdempotencyService idempotencyService;
    @Mock
    private IdempotencyGuard idempotencyGuard;

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private OrderCreateService orderCreateService;
    private final CreateOrderRequest request = new CreateOrderRequest(1L, null, "备注");

    @BeforeEach
    void setUp() {
        orderCreateService = new OrderCreateService(orderTxService, courseQueryApi, orderQueryService,
                idempotencyService, idempotencyGuard, objectMapper);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(10001L, com.campuslearn.common.enums.Role.STUDENT), "token", List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldCreateOrderAndStoreResponse() {
        when(idempotencyService.findReplay(eq(KEY), anyString(), eq(10001L))).thenReturn(Optional.empty());
        when(idempotencyGuard.tryAcquire(KEY)).thenReturn(true);
        when(courseQueryApi.purchaseInfo(1L)).thenReturn(new CoursePurchaseInfo(1L, "课程", 9900, "ON_SHELF"));
        Order order = new Order();
        order.setId(50001L);
        when(orderTxService.createOrder(eq(10001L), any(), eq(request))).thenReturn(order);
        OrderDetailVO detail = detail();
        when(orderQueryService.detail(50001L)).thenReturn(detail);

        var result = orderCreateService.create(KEY, request);

        assertThat(result.replayed()).isFalse();
        verify(idempotencyService).acquire(eq(KEY), eq(10001L), anyString());
        verify(idempotencyService).complete(eq(KEY), anyString(), eq(201));
        verify(idempotencyGuard).release(KEY);
    }

    @Test
    void shouldReplayStoredResponseWithoutBusinessExecution() throws Exception {
        String storedBody = objectMapper.writeValueAsString(detail());
        when(idempotencyService.findReplay(eq(KEY), anyString(), eq(10001L)))
                .thenReturn(Optional.of(new IdempotencyService.StoredResponse(201, storedBody)));

        var result = orderCreateService.create(KEY, request);

        assertThat(result.replayed()).isTrue();
        assertThat(result.order().orderId()).isEqualTo(1L);
        verifyNoInteractions(orderTxService, idempotencyGuard);
    }

    @Test
    void shouldRejectConcurrentSameKey() {
        when(idempotencyService.findReplay(eq(KEY), anyString(), eq(10001L))).thenReturn(Optional.empty());
        when(idempotencyGuard.tryAcquire(KEY)).thenReturn(false);

        assertThatThrownBy(() -> orderCreateService.create(KEY, request))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT));
        verify(idempotencyService, never()).acquire(anyString(), anyLong(), anyString());
    }

    @Test
    void shouldReleaseIdempotencyRecordWhenBusinessFails() {
        when(idempotencyService.findReplay(eq(KEY), anyString(), eq(10001L))).thenReturn(Optional.empty());
        when(idempotencyGuard.tryAcquire(KEY)).thenReturn(true);
        when(courseQueryApi.purchaseInfo(anyLong())).thenReturn(new CoursePurchaseInfo(1L, "课程", 9900, "ON_SHELF"));
        when(orderTxService.createOrder(anyLong(), any(), any()))
                .thenThrow(new BizException(ErrorCode.DUPLICATE_REQUEST, "重复下单"));

        assertThatThrownBy(() -> orderCreateService.create(KEY, request))
                .isInstanceOf(BizException.class);
        verify(idempotencyService).release(KEY);
        verify(idempotencyGuard).release(KEY);
        verify(idempotencyService, never()).complete(anyString(), anyString(), anyInt());
    }

    private OrderDetailVO detail() {
        return new OrderDetailVO(1L, "ORD202611300001", 10001L, 1L, Map.of("title", "课程"),
                9900, "PENDING_PAYMENT", OffsetDateTime.parse("2026-11-30T22:00:00+08:00"),
                null, null, null, null, OffsetDateTime.parse("2026-11-30T21:30:00+08:00"), null, List.of());
    }
}




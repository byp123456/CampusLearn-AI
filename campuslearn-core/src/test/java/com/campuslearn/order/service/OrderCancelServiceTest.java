package com.campuslearn.order.service;

import com.campuslearn.common.enums.Role;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.order.vo.OrderDetailVO;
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

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * D-L-17：教师/运营也可作为学习者购买课程，并取消本人订单。
 */
@ExtendWith(MockitoExtension.class)
class OrderCancelServiceTest {

    @Mock
    private OrderTxService orderTxService;
    @Mock
    private OrderQueryService orderQueryService;

    private OrderCancelService service;

    @BeforeEach
    void setUp() {
        service = new OrderCancelService(orderTxService, orderQueryService);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(10L, Role.TEACHER), "token", List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void teacherShouldCancelOwnOrder() {
        when(orderQueryService.detail(1L)).thenReturn(detail());

        assertThatCode(() -> service.cancel(1L, "买错了")).doesNotThrowAnyException();
        verify(orderTxService).cancel(1L, 10L, false, "买错了");
    }

    @Test
    void adminShouldCancelAnyOrder() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(3L, Role.ADMIN), "token", List.of()));
        when(orderQueryService.detail(1L)).thenReturn(detail());

        assertThatCode(() -> service.cancel(1L, null)).doesNotThrowAnyException();
        verify(orderTxService).cancel(1L, 3L, true, null);
    }

    private OrderDetailVO detail() {
        return new OrderDetailVO(1L, "ORD1", 10L, 2L, Map.of("title", "课程"), 9900, "PENDING_PAYMENT",
                OffsetDateTime.parse("2026-12-02T10:00:00+08:00"), null, null, null, null,
                OffsetDateTime.parse("2026-12-02T09:30:00+08:00"), null, List.of());
    }
}

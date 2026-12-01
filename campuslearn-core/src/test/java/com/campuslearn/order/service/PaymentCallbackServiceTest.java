package com.campuslearn.order.service;

import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class PaymentCallbackServiceTest {

    private static final String SECRET = "test-secret";

    @Mock
    private OrderTxService orderTxService;

    private PaymentCallbackService callbackService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        callbackService = new PaymentCallbackService(orderTxService, objectMapper, SECRET);
    }

    @Test
    void shouldVerifySignatureAndMarkOrderPaid() {
        String rawBody = payload("ORD1", "PAY1", 9900, "SUCCESS");

        callbackService.handle(rawBody, callbackService.sign(rawBody));

        verify(orderTxService).markPaid(org.mockito.ArgumentMatchers.eq("ORD1"),
                org.mockito.ArgumentMatchers.eq("PAY1"), org.mockito.ArgumentMatchers.eq(9900),
                any(LocalDateTime.class));
    }

    @Test
    void shouldRejectInvalidSignature() {
        String rawBody = payload("ORD1", "PAY1", 9900, "SUCCESS");

        assertThatThrownBy(() -> callbackService.handle(rawBody, "bad-sign"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.UNAUTHORIZED));
        verify(orderTxService, never()).markPaid(anyString(), anyString(), anyInt(), any());
    }

    @Test
    void shouldIgnoreFailedPayment() {
        String rawBody = payload("ORD1", "PAY1", 9900, "FAIL");

        callbackService.handle(rawBody, callbackService.sign(rawBody));

        verify(orderTxService, never()).markPaid(anyString(), anyString(), anyInt(), any());
    }

    @Test
    void shouldRejectMalformedBody() {
        String rawBody = "{not-json}";

        assertThatThrownBy(() -> callbackService.handle(rawBody, callbackService.sign(rawBody)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID));
    }

    private String payload(String orderNo, String paymentNo, int amountCent, String status) {
        return "{\"orderNo\":\"" + orderNo + "\",\"paymentNo\":\"" + paymentNo
                + "\",\"amountCent\":" + amountCent + ",\"status\":\"" + status
                + "\",\"paidAt\":\"2026-11-30T22:00:00+08:00\"}";
    }
}

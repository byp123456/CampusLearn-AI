package com.campuslearn.order.service;

import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HexFormat;

/**
 * 模拟支付回调（ORDER-03）：HMAC-SHA256 验签 + paymentNo 幂等 + 金额校验。
 *
 * <p>密钥来自环境变量 {@code PAYMENT_CALLBACK_SECRET}（RED-06）；签名覆盖原始请求体。
 */
@Service
public class PaymentCallbackService {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final OrderTxService orderTxService;
    private final ObjectMapper objectMapper;
    private final String secret;

    public PaymentCallbackService(OrderTxService orderTxService, ObjectMapper objectMapper,
                                  @Value("${app.payment.callback-secret:}") String secret) {
        this.orderTxService = orderTxService;
        this.objectMapper = objectMapper;
        this.secret = secret;
    }

    public void handle(String rawBody, String signature) {
        verifySignature(rawBody, signature);
        CallbackPayload payload = parse(rawBody);
        if (payload.orderNo() == null || payload.paymentNo() == null || payload.amountCent() == null
                || payload.status() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "回调参数不完整");
        }
        if ("FAIL".equalsIgnoreCase(payload.status())) {
            return; // 支付失败不改变订单状态
        }
        if (!"SUCCESS".equalsIgnoreCase(payload.status())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "非法回调状态");
        }
        orderTxService.markPaid(payload.orderNo(), payload.paymentNo(), payload.amountCent(),
                parsePaidAt(payload.paidAt()));
    }

    /**
     * 为给定请求体生成签名（供 local 模拟支付使用）。
     */
    public String sign(String rawBody) {
        if (secret == null || secret.isBlank()) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "支付回调密钥未配置");
        }
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            return HexFormat.of().formatHex(mac.doFinal(rawBody.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("支付回调签名失败", e);
        }
    }

    void verifySignature(String rawBody, String signature) {
        if (signature == null || signature.isBlank() || secret == null || secret.isBlank()) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "回调验签失败");
        }
        String expected = sign(rawBody);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                signature.toLowerCase().getBytes(StandardCharsets.UTF_8))) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "回调验签失败");
        }
    }

    private CallbackPayload parse(String rawBody) {
        try {
            return objectMapper.readValue(rawBody, CallbackPayload.class);
        } catch (JsonProcessingException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "回调请求体格式非法");
        }
    }

    private LocalDateTime parsePaidAt(String paidAt) {
        if (paidAt == null || paidAt.isBlank()) {
            return LocalDateTime.now();
        }
        try {
            return OffsetDateTime.parse(paidAt).atZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDateTime();
        } catch (Exception e) {
            return LocalDateTime.now();
        }
    }

    public record CallbackPayload(String orderNo, String paymentNo, Integer amountCent,
                                  String status, String paidAt) {
    }
}

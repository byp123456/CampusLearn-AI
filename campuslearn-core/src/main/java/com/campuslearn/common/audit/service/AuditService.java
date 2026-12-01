package com.campuslearn.common.audit.service;

import com.campuslearn.common.audit.entity.AuditLog;
import com.campuslearn.common.audit.mapper.AuditLogMapper;
import com.campuslearn.common.trace.TraceContext;
import com.campuslearn.common.web.RequestInfo;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * 审计服务（Implements.md §13，D-M1-08）：与业务写操作同事务插入，保证"有写必有审计"。
 *
 * <p>before/after 只记录规范化 JSON 的 SHA-256，不落原始敏感数据；IP 仅保留网段。
 */
@Service
public class AuditService {

    private final AuditLogMapper auditLogMapper;
    private final ObjectMapper objectMapper;

    public AuditService(AuditLogMapper auditLogMapper, ObjectMapper objectMapper) {
        this.auditLogMapper = auditLogMapper;
        this.objectMapper = objectMapper;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void record(AuditCommand command) {
        AuditLog log = new AuditLog();
        log.setActorId(command.actorId());
        log.setActorRole(command.actorRole());
        log.setAction(command.action());
        log.setTargetType(command.targetType());
        log.setTargetId(command.targetId());
        log.setBeforeHash(hash(command.before()));
        log.setAfterHash(hash(command.after()));
        log.setResult(command.success() ? "SUCCESS" : "FAILED");
        RequestInfo.IpAndUserAgent requestInfo = RequestInfo.current();
        log.setIp(requestInfo == null ? null : requestInfo.ip());
        log.setUserAgent(requestInfo == null ? null : requestInfo.userAgent());
        String traceId = TraceContext.currentTraceId();
        log.setTraceId(traceId == null || traceId.isBlank() ? "no-trace" : traceId);
        auditLogMapper.insert(log);
    }

    /**
     * 对任意对象生成稳定 SHA-256（null 返回 null）。对象需可被 Jackson 序列化。
     */
    public String hash(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return sha256Hex(objectMapper.writeValueAsBytes(value));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("审计快照序列化失败", e);
        }
    }

    static String sha256Hex(byte[] data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    static String sha256Hex(String text) {
        return sha256Hex(text.getBytes(StandardCharsets.UTF_8));
    }
}

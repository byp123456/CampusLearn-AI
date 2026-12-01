package com.campuslearn.common.idempotency.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.idempotency.entity.IdempotencyRecord;
import com.campuslearn.common.idempotency.mapper.IdempotencyRecordMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Optional;

/**
 * 幂等记录服务（D-M1-05，Implements.md §1.6）：
 * <ul>
 *   <li>同 Key + 同请求体（hash 一致）→ 返回首次结果；</li>
 *   <li>同 Key + 不同请求体 → 4003；</li>
 *   <li>并发（PROCESSING）→ 4003。</li>
 * </ul>
 * 记录有效期 24h；业务失败时删除记录允许重试。
 */
@Service
public class IdempotencyService {

    public static final String STATE_PROCESSING = "PROCESSING";
    public static final String STATE_COMPLETED = "COMPLETED";
    public static final int TTL_HOURS = 24;

    private final IdempotencyRecordMapper recordMapper;

    public IdempotencyService(IdempotencyRecordMapper recordMapper) {
        this.recordMapper = recordMapper;
    }

    public record StoredResponse(int httpStatus, String responseBody) {
    }

    public Optional<StoredResponse> findReplay(String key, String requestHash, long userId) {
        IdempotencyRecord record = recordMapper.selectById(key);
        if (record == null) {
            return Optional.empty();
        }
        assertSameOwner(record, userId);
        assertSameRequest(record, requestHash);
        if (STATE_PROCESSING.equals(record.getState())) {
            throw new BizException(ErrorCode.IDEMPOTENCY_CONFLICT, "相同请求正在处理中，请稍后重试");
        }
        return Optional.of(new StoredResponse(record.getHttpStatus(), record.getResponseBody()));
    }

    /**
     * 占位 PROCESSING（独立事务，立即对其他请求可见）；重复插入视为并发冲突。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void acquire(String key, long userId, String requestHash) {
        IdempotencyRecord record = new IdempotencyRecord();
        record.setIdempotencyKey(key);
        record.setUserId(userId);
        record.setRequestHash(requestHash);
        record.setState(STATE_PROCESSING);
        record.setCreatedAt(LocalDateTime.now());
        record.setExpiresAt(LocalDateTime.now().plusHours(TTL_HOURS));
        try {
            recordMapper.insert(record);
        } catch (DuplicateKeyException e) {
            IdempotencyRecord existing = recordMapper.selectById(key);
            if (existing == null) {
                throw new BizException(ErrorCode.IDEMPOTENCY_CONFLICT, "幂等键冲突，请重试");
            }
            assertSameRequest(existing, requestHash);
            throw new BizException(ErrorCode.IDEMPOTENCY_CONFLICT, "相同请求正在处理中，请稍后重试");
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(String key, String responseBody, int httpStatus) {
        IdempotencyRecord record = recordMapper.selectById(key);
        if (record == null) {
            return;
        }
        record.setState(STATE_COMPLETED);
        record.setResponseBody(responseBody);
        record.setHttpStatus(httpStatus);
        recordMapper.updateById(record);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void release(String key) {
        recordMapper.deleteById(key);
    }

    /**
     * 请求体规范化 SHA-256（幂等比较口径）。
     */
    public static String requestHash(String canonicalRequest) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(canonicalRequest.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    /**
     * 幂等键必须与用户绑定，防止跨用户重放他人响应（O-02）。
     */
    private void assertSameOwner(IdempotencyRecord record, long userId) {
        if (record.getUserId() == null || record.getUserId() != userId) {
            throw new BizException(ErrorCode.IDEMPOTENCY_CONFLICT, "幂等键已被其他请求使用");
        }
    }

    private void assertSameRequest(IdempotencyRecord record, String requestHash) {
        if (!record.getRequestHash().equals(requestHash)) {
            throw new BizException(ErrorCode.IDEMPOTENCY_CONFLICT,
                    "相同 Idempotency-Key 对应了不同请求体");
        }
    }

    /**
     * 清理过期记录（可由定时任务调用）。
     */
    public int purgeExpired(LocalDateTime now) {
        return recordMapper.delete(new LambdaQueryWrapper<IdempotencyRecord>()
                .lt(IdempotencyRecord::getExpiresAt, now));
    }
}


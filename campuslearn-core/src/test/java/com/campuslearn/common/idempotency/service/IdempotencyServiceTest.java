package com.campuslearn.common.idempotency.service;

import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.idempotency.entity.IdempotencyRecord;
import com.campuslearn.common.idempotency.mapper.IdempotencyRecordMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IdempotencyServiceTest {

    private static final String KEY = "key-1";
    private static final String HASH = IdempotencyService.requestHash("{\"courseId\":1}");

    @Mock
    private IdempotencyRecordMapper recordMapper;

    @Test
    void shouldReturnEmptyWhenNoRecord() {
        when(recordMapper.selectById(KEY)).thenReturn(null);

        assertThat(new IdempotencyService(recordMapper).findReplay(KEY, HASH, 10001L)).isEmpty();
    }

    @Test
    void shouldReturnStoredResponseForSameRequest() {
        IdempotencyRecord record = record(HASH, IdempotencyService.STATE_COMPLETED);
        record.setHttpStatus(201);
        record.setResponseBody("{\"orderId\":1}");
        when(recordMapper.selectById(KEY)).thenReturn(record);

        Optional<IdempotencyService.StoredResponse> replay =
                new IdempotencyService(recordMapper).findReplay(KEY, HASH, 10001L);

        assertThat(replay).isPresent();
        assertThat(replay.get().httpStatus()).isEqualTo(201);
        assertThat(replay.get().responseBody()).isEqualTo("{\"orderId\":1}");
    }

    @Test
    void shouldRejectDifferentRequestBody() {
        when(recordMapper.selectById(KEY)).thenReturn(record(HASH, IdempotencyService.STATE_COMPLETED));

        assertThatThrownBy(() -> new IdempotencyService(recordMapper).findReplay(KEY, "other-hash", 10001L))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT));
    }

    @Test
    void shouldRejectWhileProcessing() {
        when(recordMapper.selectById(KEY)).thenReturn(record(HASH, IdempotencyService.STATE_PROCESSING));

        assertThatThrownBy(() -> new IdempotencyService(recordMapper).findReplay(KEY, HASH, 10001L))
                .isInstanceOf(BizException.class);
    }

    @Test
    void shouldRejectDifferentUserReplayingKey() {
        when(recordMapper.selectById(KEY)).thenReturn(record(HASH, IdempotencyService.STATE_COMPLETED));

        assertThatThrownBy(() -> new IdempotencyService(recordMapper).findReplay(KEY, HASH, 99999L))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT));
    }

    @Test
    void requestHashShouldBeStable() {
        assertThat(IdempotencyService.requestHash("{\"a\":1}"))
                .isEqualTo(IdempotencyService.requestHash("{\"a\":1}"))
                .isNotEqualTo(IdempotencyService.requestHash("{\"a\":2}"));
    }

    private IdempotencyRecord record(String hash, String state) {
        IdempotencyRecord record = new IdempotencyRecord();
        record.setIdempotencyKey(KEY);
        record.setUserId(10001L);
        record.setRequestHash(hash);
        record.setState(state);
        return record;
    }
}


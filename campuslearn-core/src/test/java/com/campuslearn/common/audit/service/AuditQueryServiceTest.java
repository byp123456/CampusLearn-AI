package com.campuslearn.common.audit.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.common.audit.converter.AuditLogConverter;
import com.campuslearn.common.audit.entity.AuditLog;
import com.campuslearn.common.audit.mapper.AuditLogMapper;
import com.campuslearn.common.audit.vo.AuditLogVO;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuditQueryServiceTest {

    @Mock
    private AuditLogMapper auditLogMapper;
    @Mock
    private AuditLogConverter auditLogConverter;

    @Test
    void shouldReturnPagedAuditLogs() {
        AuditLog log = new AuditLog();
        log.setId(1L);
        Page<AuditLog> page = new Page<>(1, 10);
        page.setRecords(List.of(log));
        page.setTotal(1);
        when(auditLogMapper.selectPage(any(), any())).thenReturn(page);
        when(auditLogConverter.toVO(log)).thenReturn(new AuditLogVO(1L, 3L, "ADMIN", "ORDER_REFUND",
                "ORDER", "1", "SUCCESS", "10.0.0.0", "JUnit", "trace-1",
                OffsetDateTime.parse("2026-11-30T10:00:00+08:00")));

        PageResult<AuditLogVO> result = new AuditQueryService(auditLogMapper, auditLogConverter)
                .list(3L, "ORDER_REFUND", "ORDER", null, null, 1, 10);

        assertThat(result.records()).hasSize(1);
        assertThat(result.total()).isEqualTo(1);
    }

    @Test
    void shouldRejectInvalidPage() {
        assertThatThrownBy(() -> new AuditQueryService(auditLogMapper, auditLogConverter)
                .list(null, null, null, null, null, 1, 101))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PAGINATION_INVALID));
        verifyNoInteractions(auditLogMapper);
    }
}

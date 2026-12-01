package com.campuslearn.common.audit.service;

import com.campuslearn.common.audit.entity.AuditLog;
import com.campuslearn.common.audit.mapper.AuditLogMapper;
import com.campuslearn.common.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AuditServiceTest {

    @Mock
    private AuditLogMapper auditLogMapper;

    private AuditService auditService;
    private MockHttpServletRequest request;

    @BeforeEach
    void setUp() {
        auditService = new AuditService(auditLogMapper, new ObjectMapper());
        request = new MockHttpServletRequest();
        request.setRemoteAddr("192.168.1.23");
        request.addHeader("User-Agent", "JUnit/1.0");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        TraceContext.set("abc123def4567890");
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
        TraceContext.clear();
    }

    @Test
    void recordShouldFillMaskedRequestInfoAndHashes() {
        auditService.record(new AuditCommand(10001L, "ADMIN", "USER_FREEZE", "USER", "20001",
                Map.of("status", "ACTIVE"), Map.of("status", "FROZEN"), true));

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogMapper).insert(captor.capture());
        AuditLog saved = captor.getValue();

        assertThat(saved.getActorId()).isEqualTo(10001L);
        assertThat(saved.getActorRole()).isEqualTo("ADMIN");
        assertThat(saved.getAction()).isEqualTo("USER_FREEZE");
        assertThat(saved.getTargetType()).isEqualTo("USER");
        assertThat(saved.getTargetId()).isEqualTo("20001");
        assertThat(saved.getResult()).isEqualTo("SUCCESS");
        assertThat(saved.getBeforeHash()).hasSize(64).isNotEqualTo(saved.getAfterHash());
        assertThat(saved.getAfterHash()).hasSize(64);
        assertThat(saved.getIp()).isEqualTo("192.168.1.0");
        assertThat(saved.getUserAgent()).isEqualTo("JUnit/1.0");
        assertThat(saved.getTraceId()).isEqualTo("abc123def4567890");
    }

    @Test
    void recordShouldMarkFailure() {
        auditService.record(new AuditCommand(1L, "ADMIN", "ORDER_REFUND", "ORDER", "1",
                null, null, false));

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogMapper).insert(captor.capture());
        assertThat(captor.getValue().getResult()).isEqualTo("FAILED");
        assertThat(captor.getValue().getBeforeHash()).isNull();
    }

    @Test
    void shouldWorkWithoutWebRequestContext() {
        RequestContextHolder.resetRequestAttributes();

        auditService.record(new AuditCommand(1L, "SYSTEM", "JOB", "ORDER", "1", "a", "b", true));

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogMapper).insert(captor.capture());
        assertThat(captor.getValue().getIp()).isNull();
        assertThat(captor.getValue().getTraceId()).isEqualTo("abc123def4567890");
    }

    @Test
    void hashShouldBeStableAndNullSafe() {
        assertThat(auditService.hash(null)).isNull();
        assertThat(auditService.hash(Map.of("a", 1))).isEqualTo(auditService.hash(Map.of("a", 1)));
        assertThat(auditService.hash(Map.of("a", 1))).isNotEqualTo(auditService.hash(Map.of("a", 2)));
    }
}

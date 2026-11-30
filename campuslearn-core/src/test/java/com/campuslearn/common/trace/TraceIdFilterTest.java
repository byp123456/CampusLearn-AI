package com.campuslearn.common.trace;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TraceIdFilterTest {

    private final TraceIdFilter filter = new TraceIdFilter();

    @AfterEach
    void tearDown() {
        TraceContext.clear();
    }

    @Test
    void shouldReuseIncomingHeaderAndCleanMdcAfterRequest() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(TraceContext.HEADER, "abcdef1234567890");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> traceIdInChain = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> traceIdInChain.set(TraceContext.currentTraceId()));

        assertThat(traceIdInChain.get()).isEqualTo("abcdef1234567890");
        assertThat(request.getAttribute(TraceIdFilter.REQUEST_ATTRIBUTE)).isEqualTo("abcdef1234567890");
        assertThat(response.getHeader(TraceContext.HEADER)).isEqualTo("abcdef1234567890");
        assertThat(TraceContext.currentTraceId()).isNull();
    }

    @Test
    void shouldGenerateTraceIdWhenHeaderMissing() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> traceIdInChain = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> traceIdInChain.set(TraceContext.currentTraceId()));

        assertThat(traceIdInChain.get()).matches("^[0-9a-f]{16}$");
        assertThat(response.getHeader(TraceContext.HEADER)).isEqualTo(traceIdInChain.get());
        assertThat(TraceContext.currentTraceId()).isNull();
    }

    @Test
    void shouldReuseRequestAttributeOnErrorDispatch() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(TraceIdFilter.REQUEST_ATTRIBUTE, "0123456789abcdef");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> traceIdInChain = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> traceIdInChain.set(TraceContext.currentTraceId()));

        assertThat(traceIdInChain.get()).isEqualTo("0123456789abcdef");
        assertThat(response.getHeader(TraceContext.HEADER)).isEqualTo("0123456789abcdef");
    }

    @Test
    void shouldClearMdcEvenWhenChainThrows() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(() -> filter.doFilter(request, response, (req, res) -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(TraceContext.currentTraceId()).isNull();
    }
}

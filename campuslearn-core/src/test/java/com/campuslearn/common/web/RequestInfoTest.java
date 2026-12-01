package com.campuslearn.common.web;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.assertj.core.api.Assertions.assertThat;

class RequestInfoTest {

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
        RequestInfo.setTrustForwardedFor(false);
    }

    @Test
    void shouldMaskIpv4ToNetworkSegment() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.168.1.23");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertThat(RequestInfo.current().ip()).isEqualTo("192.168.1.0");
    }

    @Test
    void shouldPreferForwardedForFirstHopOnlyWhenTrusted() {
        RequestInfo.setTrustForwardedFor(true);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Forwarded-For", "10.1.2.3, 10.0.0.1");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertThat(RequestInfo.current().ip()).isEqualTo("10.1.2.0");
    }

    @Test
    void shouldIgnoreSpoofedForwardedForByDefault() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.168.1.23");
        request.addHeader("X-Forwarded-For", "10.1.2.3");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertThat(RequestInfo.current().ip()).isEqualTo("192.168.1.0");
    }

    @Test
    void shouldTruncateLongUserAgent() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("User-Agent", "A".repeat(500));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertThat(RequestInfo.current().userAgent()).hasSize(RequestInfo.MAX_USER_AGENT_LENGTH);
    }

    @Test
    void shouldReturnNullOutsideWebRequest() {
        RequestContextHolder.resetRequestAttributes();

        assertThat(RequestInfo.current()).isNull();
    }

    @Test
    void shouldMaskIpv6() {
        assertThat(RequestInfo.maskIp("2001:db8:85a3:8d3:1319:8a2e:370:7348"))
                .isEqualTo("2001:db8:85a3:8d3::");
    }
}


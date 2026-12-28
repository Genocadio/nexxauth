package com.nexxserve.nexxauth.security.web;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class ConsoleClientIpFilterTest {

    private static HttpServletRequest seen(ConsoleClientIpFilter filter, MockHttpServletRequest request)
            throws Exception {
        AtomicReference<HttpServletRequest> seen = new AtomicReference<>();
        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> seen.set((HttpServletRequest) req));
        return seen.get();
    }

    private static MockHttpServletRequest fromConsole(String ip, String secret) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/auth/options");
        request.setRemoteAddr("198.51.100.1");
        if (ip != null) request.addHeader(ConsoleClientIpFilter.CLIENT_IP_HEADER, ip);
        if (secret != null) request.addHeader(ConsoleClientIpFilter.SECRET_HEADER, secret);
        return request;
    }

    @Test
    void theRightSecretMakesTheConsolesClaimTheClientIp() throws Exception {
        HttpServletRequest request = seen(new ConsoleClientIpFilter("s3cret"), fromConsole("203.0.113.9", "s3cret"));
        assertEquals("203.0.113.9", request.getRemoteAddr());
        // Nothing after the filter sees the secret.
        assertNull(request.getHeader(ConsoleClientIpFilter.SECRET_HEADER));
        assertFalse(Collections.list(request.getHeaderNames()).stream()
                .anyMatch(ConsoleClientIpFilter.SECRET_HEADER::equalsIgnoreCase));
    }

    @Test
    void aWrongOrMissingSecretLeavesTheConnectingAddress() throws Exception {
        assertEquals("198.51.100.1",
                seen(new ConsoleClientIpFilter("s3cret"), fromConsole("203.0.113.9", "guess")).getRemoteAddr());
        assertEquals("198.51.100.1",
                seen(new ConsoleClientIpFilter("s3cret"), fromConsole("203.0.113.9", null)).getRemoteAddr());
        // With no secret configured, no claim is ever believed.
        HttpServletRequest unset = seen(new ConsoleClientIpFilter(""), fromConsole("203.0.113.9", ""));
        assertEquals("198.51.100.1", unset.getRemoteAddr());
        assertNull(unset.getHeader(ConsoleClientIpFilter.CLIENT_IP_HEADER));
    }

    @Test
    void onlyAnIpLiteralIsTaken() throws Exception {
        assertEquals("198.51.100.1",
                seen(new ConsoleClientIpFilter("s3cret"), fromConsole("evil.example", "s3cret")).getRemoteAddr());
        assertEquals("2001:db8:0:0:0:0:0:1",
                seen(new ConsoleClientIpFilter("s3cret"), fromConsole("2001:db8::1", "s3cret")).getRemoteAddr());
    }
}

package com.nexxserve.nexxauth.util;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Resolves the client IP for rate limiting and audit logging, honouring
 * {@code X-Forwarded-For} only when the deployment is behind a trusted proxy
 * (the {@code app.rate-limit.use-forwarded-for} flag). Shared so the rate
 * limiter and the audit log agree on who the client is.
 */
public final class ClientIps {

    private ClientIps() {
    }

    public static String resolve(HttpServletRequest request, boolean useForwardedFor) {
        if (useForwardedFor) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                return forwarded.split(",")[0].trim();
            }
        }
        return request.getRemoteAddr();
    }

    public static String resolveCountry(HttpServletRequest request) {
        if (request == null) return null;
        String[] headers = {"CF-IPCountry", "X-Vercel-IP-Country", "X-Country-Code", "X-Geo-Country", "CloudFront-Viewer-Country"};
        for (String h : headers) {
            String v = request.getHeader(h);
            if (v != null && !v.isBlank() && !"XX".equalsIgnoreCase(v.trim())) {
                return v.trim().toUpperCase();
            }
        }
        return null;
    }
}

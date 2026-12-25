package com.nexxserve.nexxauth.security.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.function.Supplier;

/**
 * Lets a metrics scrape in with {@code Authorization: Bearer <METRICS_SCRAPE_TOKEN>}.
 * Metrics show traffic and failure levels across all tenants, so with no token
 * configured every scrape is refused.
 */
@Component
public class MetricsScrapeAuthorization implements AuthorizationManager<RequestAuthorizationContext> {

    private static final String BEARER = "Bearer ";

    private final byte[] token;

    public MetricsScrapeAuthorization(@Value("${app.monitoring.scrape-token:}") String token) {
        this.token = token.isBlank() ? null : token.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public AuthorizationResult authorize(Supplier<? extends Authentication> authentication,
                                         RequestAuthorizationContext context) {
        String header = context.getRequest().getHeader("Authorization");
        if (token == null || header == null || !header.startsWith(BEARER)) {
            return new AuthorizationDecision(false);
        }
        byte[] presented = header.substring(BEARER.length()).getBytes(StandardCharsets.UTF_8);
        return new AuthorizationDecision(MessageDigest.isEqual(token, presented));
    }
}

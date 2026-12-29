package com.nexxserve.nexxauth.security.ratelimit;

import java.util.regex.Pattern;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.exception.ErrorResponseWriter;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.util.ClientIps;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

/**
 * Applies the per-IP token bucket to the credential-based endpoints
 * (login/register/refresh, incl. org auth) and the public slug-suggestions
 * lookup before any auth work happens, so brute-force attempts are throttled
 * cheaply. Blocked requests get a 429 with a {@code Retry-After} header and
 * the unified error body.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final String LOGIN_PATH = "/auth/login";
    private static final String REGISTER_PATH = "/auth/register";
    private static final String REFRESH_PATH = "/auth/refresh";
    private static final String SUGGESTIONS_PATH = "/slug-suggestions";
    private static final String CREATE_PLATFORM_PATH = "/platforms";
    /** System owner sign-in and first-password setup (one-time token). */
    private static final String SYSTEM_SIGN_IN_PATH = "/system/sign-in";
    private static final String SYSTEM_SETUP_PATH = "/system/setup";
    /** Invitation links: opening and answering one checks its secret token. */
    private static final Pattern INVITATION_TOKEN_PATH =
            Pattern.compile("^/invitations/(preview|accept|decline)$");
    /** Sending invitations: /{slug}/invitations and /{slug}/invitations/{id}/resend. */
    private static final Pattern INVITATION_SEND_PATH =
            Pattern.compile("^/[^/]+/invitations(/[^/]+/resend)?$");
    /** Org auth flows that send a code or link: verifications/request, a sign-in code resend. */
    private static final Pattern VERIFICATION_REQUEST_PATH =
            Pattern.compile("^/[^/]+/auth/(verifications/request|login/code/resend)$");
    /** Org auth flows that check a code: verify, reset confirm, delete, sign-in code. */
    private static final Pattern VERIFICATION_VERIFY_PATH =
            Pattern.compile(
                    "^/[^/]+/auth/(verifications/verify|password-reset/confirm|delete-account"
                            + "|login/code)$");
    /** Console flows that email a code. */
    private static final Pattern PLATFORM_CODE_REQUEST_PATH =
            Pattern.compile("^/auth/(email-verification/resend|password-reset/request)$");
    /** Console flows that check an emailed code. */
    private static final Pattern PLATFORM_CODE_VERIFY_PATH =
            Pattern.compile("^/auth/(email-verification/verify|password-reset/confirm|authenticator/verify)$");
    // Platform auth is /auth/...; org auth is /{slug}/auth/... — one extra path
    // segment, which is how the two are told apart below.

    private final RateLimitService rateLimitService;
    private final RateLimitProperties properties;
    private final ErrorResponseWriter errorResponseWriter;
    private final AuthAuditService audit;

    public RateLimitFilter(RateLimitService rateLimitService, RateLimitProperties properties,
                           ErrorResponseWriter errorResponseWriter, AuthAuditService audit) {
        this.rateLimitService = rateLimitService;
        this.properties = properties;
        this.errorResponseWriter = errorResponseWriter;
        this.audit = audit;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        RateLimitProperties.Limit limit = limitFor(path);

        // Credential endpoints are POST-only; the public slug-suggestions
        // lookup is a GET that still needs the same per-IP protection.
        boolean rateLimited = limit != null
                && (HttpMethod.POST.matches(request.getMethod())
                || (HttpMethod.GET.matches(request.getMethod()) && SUGGESTIONS_PATH.equals(path)));

        if (rateLimited) {
            Optional<Long> retryAfter = rateLimitService.tryConsume(endpointFor(path) + ":"
                    + ClientIps.resolve(request), limit);
            if (retryAfter.isPresent()) {
                String ip = ClientIps.resolve(request);
                String domain = extractDomain(request);
                String endpoint = endpointFor(path);
                audit.logRisk(LogLevel.WARN, AuthAuditService.RATE_LIMIT_EXCEEDED,
                        ip, domain,
                        "endpoint=" + endpoint + " retryAfter=" + retryAfter.get());
                response.setHeader(HttpHeaders.RETRY_AFTER, retryAfter.get().toString());
                errorResponseWriter.write(response, HttpStatus.TOO_MANY_REQUESTS,
                        "Too many requests, please try again later", path);
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    private RateLimitProperties.Limit limitFor(String path) {
        if (LOGIN_PATH.equals(path) || isOrgAuth(path, "login") || isOrgAuth(path, "identify")
                || SYSTEM_SIGN_IN_PATH.equals(path)) {
            return properties.getLogin();
        }
        if (REGISTER_PATH.equals(path) || isOrgAuth(path, "register")) {
            return properties.getRegister();
        }
        if (REFRESH_PATH.equals(path) || isOrgAuth(path, "refresh")) {
            return properties.getRefresh();
        }
        if (SUGGESTIONS_PATH.equals(path)) {
            return properties.getSuggestions();
        }
        if (CREATE_PLATFORM_PATH.equals(path)) {
            return properties.getRegister();
        }
        if (SYSTEM_SETUP_PATH.equals(path) || INVITATION_TOKEN_PATH.matcher(path).matches()) {
            return properties.getVerificationVerify();
        }
        if (INVITATION_SEND_PATH.matcher(path).matches()) {
            return properties.getVerificationRequest();
        }
        if (VERIFICATION_REQUEST_PATH.matcher(path).matches()
                || PLATFORM_CODE_REQUEST_PATH.matcher(path).matches()) {
            return properties.getVerificationRequest();
        }
        if (VERIFICATION_VERIFY_PATH.matcher(path).matches()
                || PLATFORM_CODE_VERIFY_PATH.matcher(path).matches()) {
            return properties.getVerificationVerify();
        }
        return null;
    }

    private String extractDomain(jakarta.servlet.http.HttpServletRequest request) {
        String host = request.getHeader("Host");
        if (host == null || host.isBlank()) return null;
        int colon = host.lastIndexOf(":");
        return colon > 0 ? host.substring(0, colon) : host;
    }

    private boolean isOrgAuth(String path, String endpoint) {
        // Org auth is /{slug}/auth/{endpoint} (a slug prefix); platform auth is
        // /auth/{endpoint}. The org form has exactly three path separators.
        return path.endsWith("/auth/" + endpoint)
                && path.chars().filter(c -> c == '/').count() == 3;
    }

    private String endpointFor(String path) {
        if (VERIFICATION_REQUEST_PATH.matcher(path).matches()) {
            return "org-verification-request";
        }
        if (VERIFICATION_VERIFY_PATH.matcher(path).matches()) {
            return "org-verification-verify";
        }
        if (PLATFORM_CODE_REQUEST_PATH.matcher(path).matches()) {
            return "platform-code-request";
        }
        if (PLATFORM_CODE_VERIFY_PATH.matcher(path).matches()) {
            return "platform-code-verify";
        }
        String endpoint = path.substring(path.lastIndexOf('/') + 1);
        // Org auth is a separate auth system: give it its own bucket so
        // brute-forcing org logins cannot exhaust the platform budget (and
        // vice versa).
        if (isOrgAuth(path, endpoint)) {
            return "org-" + endpoint;
        }
        return endpoint;
    }
}

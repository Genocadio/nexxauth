package com.nexxserve.nexxauth.security.client;

import com.nexxserve.nexxauth.security.OrgUserPrincipal;
import com.nexxserve.nexxauth.security.UnauthenticatedLogThrottle;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.entity.Permission;
import com.nexxserve.nexxauth.exception.ErrorResponseWriter;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.audit.LogService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import com.nexxserve.nexxauth.security.system.SystemJwtAuthenticationFilter;
import java.util.regex.Pattern;

/**
 * Enforces the client access rules for organisation endpoints.
 * <p>
 * <b>With {@code X-Client-Id}:</b>
 * <ul>
 *   <li>unknown or disabled clients are rejected (401/403);</li>
 *   <li>clients that require authentication must present their static token as
 *       {@code Authorization: Bearer <token>} — the valid token authenticates
 *       the request (scoped to the client's organisation) for the
 *       {@link com.nexxserve.nexxauth.entity.ClientService}s the client was
 *       given, which only SERVER clients can hold;</li>
 *   <li>clients that do not require authentication (web, and apps without
 *       auth) may reach the organisation auth endpoints anonymously (login,
 *       register, refresh, logout), and — when the request also carries a valid
 *       org-user JWT (already set by the {@link OrgJwtAuthenticationFilter}) —
 *       the org user proceeds to the org API under their own roles/permissions
 *       instead of being blocked.</li>
 * </ul>
 * <b>Without {@code X-Client-Id} (default-deny):</b> an org user from a foreign
 * origin (a browser {@code Origin} that is not this server's own) is rejected
 * with 403 — external browser access to an organisation's API requires a client.
 * The self/server path passes through: the admin console (a platform user, no
 * org token) and the server-side org portal (no {@code Origin} header).
 * <p>
 * Runs after the JWT filters, so a present {@code X-Client-Id} always wins
 * over a bearer JWT for auth-required clients; for no-auth clients a valid
 * org-user JWT takes precedence (the client identity is not used for access).
 */
@Component
public class ClientTokenFilter extends OncePerRequestFilter {

    static final String CLIENT_ID_HEADER = "X-Client-Id";

    private static final String BEARER_PREFIX = "Bearer ";
    // Platform auth is /auth/...; the org auth paths are at a platform's clean
    // root origin /{slug}/auth/(login|register|refresh|logout) — the pattern
    // requires the slug segment, so platform /auth/login can never match.
    // refresh/logout are allowed for no-auth clients because they validate the
    // opaque refresh token server-side (rotation + family revocation on reuse),
    // the same security model as the platform /auth/refresh endpoint. The
    // verification + password-reset paths are public org auth flows too
    // (no-auth clients only reach org auth endpoints), and so is the read-only
    // options lookup a login screen starts with, the identifier-first
    // lookup and the code a sign-in sent.
    private static final Pattern ORG_AUTH_PATH =
            Pattern.compile("^/(?!api/)[^/]+/auth/(options|identify|login|login/code|login/code/resend|register|refresh|logout|delete-account|"
                    + "verifications/(request|verify|complete)|password-reset/confirm)$");

    private final ClientCache clientCache;
    private final ErrorResponseWriter errorResponseWriter;
    private final LogService logService;
    private final UnauthenticatedLogThrottle logThrottle;

    public ClientTokenFilter(ClientCache clientCache, ErrorResponseWriter errorResponseWriter, LogService logService,
                             UnauthenticatedLogThrottle logThrottle) {
        this.logThrottle = logThrottle;
        this.clientCache = clientCache;
        this.errorResponseWriter = errorResponseWriter;
        this.logService = logService;
    }

    /** Client tokens never apply to the system owner API. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return SystemJwtAuthenticationFilter.isSystemPath(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String clientIdHeader = request.getHeader(CLIENT_ID_HEADER);
        if (clientIdHeader == null) {
            // No client id: a cross-origin org user is not allowed "outside"
            // (a client must be configured for external browser access). The
            // self/server path (no foreign Origin — the admin console as a
            // platform user, and the server-side org portal) passes through.
            if (isOrgUserAuthenticated() && isCrossOrigin(request)) {
                write(response, HttpStatus.FORBIDDEN,
                        "Organisation access from a foreign origin requires a client id",
                        request.getRequestURI());
                return;
            }
            filterChain.doFilter(request, response);
            return;
        }

        OrganisationClient client = clientCache.findByClientKey(clientIdHeader.trim()).orElse(null);
        if (client == null) {
            logFailure(request, null, clientIdHeader.trim(), "Unknown client");
            write(response, HttpStatus.UNAUTHORIZED, "Unknown client", request.getRequestURI());
            return;
        }
        if (!client.isEnabled()) {
            logFailure(request, client, client.getClientKey(), "Client is disabled");
            write(response, HttpStatus.FORBIDDEN, "Client is disabled", request.getRequestURI());
            return;
        }

        if (client.isRequireAuthentication()) {
            String header = request.getHeader("Authorization");
            String token = header != null && header.startsWith(BEARER_PREFIX)
                    ? header.substring(BEARER_PREFIX.length())
                    : null;
            if (token == null || !ClientTokens.matches(token, client.getTokenHash())) {
                logFailure(request, client, client.getClientKey(), "Invalid client token");
                write(response, HttpStatus.UNAUTHORIZED, "Invalid client token", request.getRequestURI());
                return;
            }
            ClientPrincipal principal = new ClientPrincipal(client.getId(), client.getName(), client.getType(),
                    client.getOrganisation().getId(), client.getServices());
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(principal, null, authoritiesOf(principal)));
            filterChain.doFilter(request, response);
            return;
        }

        // No-auth client (web, or apps without auth): the client itself cannot
        // reach the org API beyond the org auth endpoints (login, register,
        // refresh, logout), but a valid org-user JWT (authenticated earlier by
        // OrgJwtAuthenticationFilter) proceeds under that user's own
        // roles/permissions.
        if (isOrgUserAuthenticated()) {
            filterChain.doFilter(request, response);
            return;
        }

        if (!ORG_AUTH_PATH.matcher(request.getRequestURI()).matches()) {
            logFailure(request, client, client.getClientKey(),
                    "Client cannot access this endpoint: " + request.getRequestURI());
            write(response, HttpStatus.FORBIDDEN,
                    "This client type can only access the organisation auth endpoints",
                    request.getRequestURI());
            return;
        }
        filterChain.doFilter(request, response);
    }

    /** True when the request already carries a valid org-user JWT. */
    private boolean isOrgUserAuthenticated() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof OrgUserPrincipal;
    }

    /** True when the request carries an {@code Origin} that is not this server's
     * own (an absent origin — curl, server-to-server, same-tab navigation — or a
     * matching same-origin header counts as self). */
    private boolean isCrossOrigin(HttpServletRequest request) {
        String origin = request.getHeader("Origin");
        if (origin == null || origin.isBlank()) {
            return false;
        }
        String own = ownOrigin(request);
        return own == null || !origin.equals(own);
    }

    /**
     * Resolves this server's own origin from the container's parsed view of the
     * request ({@link HttpServletRequest#getServerName()}, {@link
     * HttpServletRequest#getScheme()}, {@link HttpServletRequest#getServerPort()}).
     *
     * <p>Deliberately does <em>not</em> read the raw {@code X-Forwarded-Host}
     * header. A proxy that appends to it (nginx's default
     * {@code $proxy_add_x_forwarded_host}) yields a comma-joined value such as
     * {@code "evil.example, auth.nexxserve.dev"}, which can never equal a real
     * {@code Origin} header and would therefore reject every legitimate
     * same-origin browser request with a 403. Using the framework's parsed view
     * keeps this comparison consistent with how the rest of the application
     * (CORS, redirect and URL construction) already resolves the request URL.
     */
    static String ownOrigin(HttpServletRequest request) {
        String host = request.getServerName();
        if (host == null || host.isBlank()) {
            return null;
        }
        String scheme = request.getScheme();
        int port = request.getServerPort();
        String portSuffix = (scheme.equals("https") && port == 443) || (scheme.equals("http") && port == 80)
                ? "" : ":" + port;
        return scheme + "://" + host + portSuffix;
    }

    private void logFailure(HttpServletRequest request, OrganisationClient client, String clientKey, String detail) {
        Long orgId = client != null && client.getOrganisation() != null ? client.getOrganisation().getId() : null;
        try {
            if (!logThrottle.allow("client_failure")) {
                return;
            }
            logService.logEvent(LogLevel.WARN, LogCategory.SECURITY,
                    AuthAuditService.ORG_LOGIN_FAILURE, detail,
                    null, orgId, null, detail, clientKey, null);
        } catch (Exception ignored) {
            // Never let logging break the filter
        }
    }

    private void write(HttpServletResponse response, HttpStatus status, String message, String path)
            throws IOException {
        errorResponseWriter.write(response, status, message, path);
    }

    /** {@code ORG_USER} plus exactly the permissions the client's services give it. */
    private static List<SimpleGrantedAuthority> authoritiesOf(ClientPrincipal principal) {
        List<SimpleGrantedAuthority> authorities = new ArrayList<>();
        authorities.add(new SimpleGrantedAuthority("ORG_USER"));
        for (Permission permission : principal.permissions()) {
            authorities.add(new SimpleGrantedAuthority("PERM_" + permission.name()));
        }
        return List.copyOf(authorities);
    }
}

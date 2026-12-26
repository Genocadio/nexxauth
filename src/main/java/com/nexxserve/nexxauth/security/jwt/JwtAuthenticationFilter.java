package com.nexxserve.nexxauth.security.jwt;

import com.nexxserve.nexxauth.security.AuthenticatedUser;
import com.nexxserve.nexxauth.security.UnauthenticatedLogThrottle;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.PlatformMembership;
import com.nexxserve.nexxauth.entity.PlatformUser;
import com.nexxserve.nexxauth.entity.Role;
import com.nexxserve.nexxauth.repository.PlatformMembershipRepository;
import com.nexxserve.nexxauth.repository.PlatformUserRepository;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.audit.LogService;
import com.nexxserve.nexxauth.util.Slugs;
import com.nexxserve.nexxauth.security.system.SystemJwtAuthenticationFilter;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Reads {@code Authorization: Bearer <access token>} and, when the signature is
 * valid, re-validates the account against the database before authenticating.
 * The token names only the account; its role comes from its membership in the
 * platform the path starts with ({@code /{slug}/...}), looked up per request,
 * so disabling, removal and role changes take effect immediately. Invalid or
 * disabled accounts are left unauthenticated so the entry point answers 401.
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final PlatformUserRepository platformUserRepository;
    private final PlatformMembershipRepository membershipRepository;
    private final LogService logService;
    private final UnauthenticatedLogThrottle logThrottle;

    public JwtAuthenticationFilter(JwtService jwtService, PlatformUserRepository platformUserRepository,
                                   PlatformMembershipRepository membershipRepository, LogService logService,
                                   UnauthenticatedLogThrottle logThrottle) {
        this.logThrottle = logThrottle;
        this.jwtService = jwtService;
        this.platformUserRepository = platformUserRepository;
        this.membershipRepository = membershipRepository;
        this.logService = logService;
    }

    /** Actuator calls carry no platform token (a metrics scrape sends its own bearer secret),
     * and the system owner API accepts only owner tokens. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getRequestURI().startsWith(request.getContextPath() + "/actuator/")
                || SystemJwtAuthenticationFilter.isSystemPath(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith(BEARER_PREFIX)
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            try {
                Claims claims = jwtService.parseAccessToken(header.substring(BEARER_PREFIX.length()));
                Long userId = Long.valueOf(claims.getSubject());
                platformUserRepository.findById(userId)
                        .filter(PlatformUser::isEnabled)
                        .ifPresent(user -> authenticate(user, platformSlugOf(request)));
            } catch (JwtException | IllegalArgumentException e) {
                // Invalid/expired JWT: leave unauthenticated -> entry point answers 401
                logInvalidToken(e);
            }
        }
        filterChain.doFilter(request, response);
    }

    private void authenticate(PlatformUser user, String platformSlug) {
        Optional<PlatformMembership> membership = platformSlug == null ? Optional.empty()
                : membershipRepository.findByPlatformUserIdAndPlatformSlug(user.getId(), platformSlug);
        Role role = membership.map(PlatformMembership::getRole).orElse(null);
        Long platformId = membership.map(m -> m.getPlatform().getId()).orElse(null);
        AuthenticatedUser principal = new AuthenticatedUser(user.getId(), user.getEmail(), role, platformId);
        List<SimpleGrantedAuthority> authorities = role == null ? List.of()
                : List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, authorities));
    }

    /** The {@code {slug}} a path starts with, or {@code null} for root API
     * paths such as {@code /auth/me} or {@code /platforms}. */
    static String platformSlugOf(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        int end = path.indexOf('/', 1);
        String first = end < 0 ? path.substring(1) : path.substring(1, end);
        return first.isEmpty() || Slugs.isReservedPlatformSlug(first) ? null : first;
    }

    private void logInvalidToken(RuntimeException e) {
        if (!logThrottle.allow("invalid_token")) return;
        try {
            logService.logEvent(LogLevel.WARN, LogCategory.SECURITY,
                    AuthAuditService.PLATFORM_LOGIN_FAILURE, "Invalid or expired JWT token",
                    null, null, null, e.getMessage(), null, null);
        } catch (RuntimeException logFailure) {
            // Never let audit logging break authentication; the request goes on unauthenticated.
            logger.warn("Could not record an invalid platform token", logFailure);
        }
    }
}

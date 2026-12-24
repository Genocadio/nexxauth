package com.nexxserve.nexxauth.security.jwt;

import com.nexxserve.nexxauth.security.OrgUserPrincipal;
import com.nexxserve.nexxauth.security.UnauthenticatedLogThrottle;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.Permission;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.audit.LogService;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Reads {@code Authorization: Bearer <org access token>} (signed by the
 * organisation's own RSA key) and, when the signature is valid, re-validates
 * the org user against the database before authenticating - so disabled users
 * and role/permission changes take effect immediately. Runs after the platform
 * filter; org tokens are simply ignored by the platform filter (wrong key).
 */
@Component
public class OrgJwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    /** While a gating action (CHANGE_PASSWORD) is pending the user may only
     * reach the change-password endpoint; for VERIFY_EMAIL / VERIFY_PHONE
     * action tokens (when not blocked by temporaryPassword), the user may also
     * read /users/me or manage their own emails/phones before verifying. */
    private static final Pattern CHANGE_PASSWORD_ENDPOINT =
            Pattern.compile("^/(?!api/)[^/]+/organisations/\\d+/users/me/change-password$");

    private static final Pattern SELF_SERVICE_ACTION_ENDPOINTS =
            Pattern.compile("^/(?!api/)[^/]+/organisations/\\d+/users/me(/change-password|/emails(/\\d+(/primary)?)?|/phones(/\\d+(/primary)?)?)?$");

    /** Pre-compiled: does this path target an org-scoped endpoint? */
    private static final Pattern ORG_SCOPED_PATH =
            Pattern.compile("^/(?!api/)[^/]+/organisations(/.*)?$");

    private final OrgJwtService orgJwtService;
    private final OrganisationUserRepository organisationUserRepository;
    private final LogService logService;
    private final UnauthenticatedLogThrottle logThrottle;

    public OrgJwtAuthenticationFilter(OrgJwtService orgJwtService,
                                      OrganisationUserRepository organisationUserRepository,
                                      LogService logService,
                                      UnauthenticatedLogThrottle logThrottle) {
        this.logThrottle = logThrottle;
        this.orgJwtService = orgJwtService;
        this.organisationUserRepository = organisationUserRepository;
        this.logService = logService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // Org tokens only ever apply to organisation-scoped endpoints (now at
        // /{slug}/organisations/..., including the bare list path). On any
        // other path (platform auth, platform users, ...) an org token must
        // stay unauthenticated so the platform entry point answers 401.
        return !ORG_SCOPED_PATH.matcher(request.getRequestURI()).matches();
    }

    /** True when the request targets an endpoint that stays reachable while a
     * gating action is pending (e.g. completing the change-password action or
     * managing own address before verification). */
    private boolean isActionEndpoint(HttpServletRequest request) {
        return SELF_SERVICE_ACTION_ENDPOINTS.matcher(request.getRequestURI()).matches();
    }

    private boolean isChangePasswordEndpoint(HttpServletRequest request) {
        return CHANGE_PASSWORD_ENDPOINT.matcher(request.getRequestURI()).matches();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith(BEARER_PREFIX)
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            String token = header.substring(BEARER_PREFIX.length());
            try {
                Claims claims;
                boolean isActionToken = false;
                try {
                    claims = orgJwtService.parseAccessToken(token);
                } catch (JwtException e) {
                    if (isActionEndpoint(request)) {
                        claims = orgJwtService.parseActionToken(token);
                        isActionToken = true;
                        // Only a "gated" token (the user fully signed in and
                        // just has a pending action) may act as the user. Code
                        // request hints and pre-2FA challenge tokens never
                        // authenticate anything.
                        if (!OrgJwtService.STAGE_GATED.equals(OrgJwtService.stageOf(claims))) {
                            throw new JwtException("Action token cannot authenticate this request");
                        }
                    } else {
                        throw e;
                    }
                }
                final boolean actionToken = isActionToken;
                final Long tokenOrgId = OrgJwtService.orgIdOf(claims);
                Long userId = Long.valueOf(claims.getSubject());
                organisationUserRepository.findWithRolesById(userId)
                        .filter(OrganisationUser::isEnabled)
                        .filter(user -> !user.isDeleted())
                        // The token must be for the user's own organisation.
                        .filter(user -> user.getOrganisation().getId().equals(tokenOrgId))
                        // A pending temporary password restricts access strictly to
                        // /users/me/change-password; other action tokens (e.g.
                        // VERIFY_EMAIL / VERIFY_PHONE) may also reach /users/me and
                        // own email/phone endpoints.
                        .filter(user -> user.isTemporaryPassword()
                                ? isChangePasswordEndpoint(request)
                                : (!actionToken || isActionEndpoint(request)))
                        .ifPresent(user -> {
                            Set<Permission> permissions = user.getRoles().stream()
                                    .flatMap(role -> role.getPermissions().stream())
                                    .collect(Collectors.toUnmodifiableSet());
                            OrgUserPrincipal principal = new OrgUserPrincipal(
                                    user.getId(), user.getOrganisation().getId(), permissions);
                            List<SimpleGrantedAuthority> authorities = new ArrayList<>();
                            authorities.add(new SimpleGrantedAuthority("ORG_USER"));
                            permissions.forEach(permission ->
                                    authorities.add(new SimpleGrantedAuthority("PERM_" + permission.name())));
                            UsernamePasswordAuthenticationToken authentication =
                                    new UsernamePasswordAuthenticationToken(principal, null, authorities);
                            SecurityContextHolder.getContext().setAuthentication(authentication);
                        });
            } catch (JwtException | IllegalArgumentException e) {
                // Log invalid/expired org JWT — leave unauthenticated -> entry point answers 401
                try {
                    if (logThrottle.allow("invalid_token")) logService.logEvent(LogLevel.WARN, LogCategory.SECURITY,
                            AuthAuditService.ORG_LOGIN_FAILURE, "Invalid or expired org JWT token",
                            null, null, null, e.getMessage(), null, null);
                } catch (Exception ignored) {
                    // Never let logging break the filter
                }
            }
        }
        filterChain.doFilter(request, response);
    }
}

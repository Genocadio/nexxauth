package com.nexxserve.nexxauth.security.system;

import com.nexxserve.nexxauth.entity.SystemOwner;
import com.nexxserve.nexxauth.repository.SystemOwnerRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates {@code /system/**} requests carrying a system owner token, and
 * only those paths: platform and organisation filters skip {@code /system/},
 * so no other token is ever looked at here, and an owner token is never
 * accepted anywhere else. The owner is re-checked against the database on
 * every request: a disabled owner, or a token from before the current
 * password, is left unauthenticated.
 */
@Component
public class SystemJwtAuthenticationFilter extends OncePerRequestFilter {

    public static final String PATH_PREFIX = "/system/";
    public static final String ROLE = "ROLE_SYSTEM_OWNER";
    private static final String BEARER_PREFIX = "Bearer ";

    private final SystemJwtService jwtService;
    private final SystemOwnerRepository owners;

    public SystemJwtAuthenticationFilter(SystemJwtService jwtService, SystemOwnerRepository owners) {
        this.jwtService = jwtService;
        this.owners = owners;
    }

    /** Whether {@code request} is on the system owner API. */
    public static boolean isSystemPath(HttpServletRequest request) {
        return request.getRequestURI().substring(request.getContextPath().length()).startsWith(PATH_PREFIX);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !isSystemPath(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith(BEARER_PREFIX)) {
            try {
                Claims claims = jwtService.parse(header.substring(BEARER_PREFIX.length()));
                owners.findById(Long.valueOf(claims.getSubject()))
                        .filter(owner -> stillValid(owner, claims))
                        .ifPresent(SystemJwtAuthenticationFilter::authenticate);
            } catch (JwtException | IllegalArgumentException invalid) {
                // Left unauthenticated: the entry point answers 401.
            }
        }
        filterChain.doFilter(request, response);
    }

    private static boolean stillValid(SystemOwner owner, Claims claims) {
        Long version = claims.get(SystemJwtService.PASSWORD_VERSION, Long.class);
        return owner.isEnabled() && owner.hasPassword()
                && version != null && version == SystemJwtService.passwordVersion(owner);
    }

    private static void authenticate(SystemOwner owner) {
        SystemOwnerPrincipal principal = new SystemOwnerPrincipal(owner.getId(), owner.getEmail());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                principal, null, List.of(new SimpleGrantedAuthority(ROLE))));
    }
}

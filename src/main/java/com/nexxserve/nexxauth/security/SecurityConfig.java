package com.nexxserve.nexxauth.security;

import com.nexxserve.nexxauth.security.web.MetricsScrapeAuthorization;
import com.nexxserve.nexxauth.security.client.ClientTokenFilter;
import com.nexxserve.nexxauth.security.jwt.JwtAuthenticationFilter;
import com.nexxserve.nexxauth.security.jwt.OrgJwtAuthenticationFilter;
import com.nexxserve.nexxauth.security.web.OrganisationIdFilter;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.exception.ErrorResponseWriter;
import com.nexxserve.nexxauth.service.audit.LogService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import com.nexxserve.nexxauth.security.system.SystemJwtAuthenticationFilter;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfigurationSource;

/**
 * Stateless JWT security. Auth endpoints (login/register/refresh/logout) are
 * public; everything else requires a valid access token. Platform write
 * operations additionally require the {@code SUPER_USER} role (both via URL
 * rules here and {@code @PreAuthorize} at method level as defense in depth).
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtAuthenticationFilter jwtFilter,
                                                   OrgJwtAuthenticationFilter orgJwtFilter,
                                                   ClientTokenFilter clientTokenFilter,
                                                   OrganisationIdFilter orgIdFilter,
                                                   SystemJwtAuthenticationFilter systemFilter,
                                                   CorsConfigurationSource corsConfigurationSource,
                                                   ErrorResponseWriter errorResponseWriter,
                                                   LogService logService,
                                                   MetricsScrapeAuthorization metricsScrape) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(entryPoint(errorResponseWriter, logService))
                        .accessDeniedHandler(accessDeniedHandler(errorResponseWriter, logService)))
                .authorizeHttpRequests(auth -> auth
                        // Actuator health/info: open so monitoring probes need no token.
                        // Unauthenticated health probe for uptime monitoring (separate from actuator).
                        .requestMatchers("/health").permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        // System owner API: its own sign-in and one-time setup are open;
                        // everything else needs an owner token (SystemJwtAuthenticationFilter).
                        .requestMatchers(HttpMethod.POST, "/system/sign-in", "/system/setup").permitAll()
                        .requestMatchers("/system/**").hasRole("SYSTEM_OWNER")
                        // Metrics for the operator's scraper only (METRICS_SCRAPE_TOKEN).
                        .requestMatchers(HttpMethod.GET, "/actuator/prometheus").access(metricsScrape)
                        // The OpenAPI description of this API (API_DOCS_ENABLED=false turns it off).
                        .requestMatchers(HttpMethod.GET, "/v3/api-docs", "/v3/api-docs/**").permitAll()
                        // nexxnotify's delivery reports, authenticated by its HMAC signature.
                        .requestMatchers(HttpMethod.POST, "/integrations/nexxnotify/delivery-status").permitAll()
                        // Platform (console) auth at the clean root origin.
                        .requestMatchers("/auth/login", "/auth/register",
                                "/auth/refresh", "/auth/logout").permitAll()
                        // Console email codes: finishing a sign-in's email
                        // verification and resetting a forgotten password.
                        .requestMatchers(HttpMethod.GET, "/auth/options").permitAll()
                        .requestMatchers(HttpMethod.POST, "/auth/email-verification/verify",
                                "/auth/email-verification/resend", "/auth/password-reset/request",
                                "/auth/password-reset/confirm", "/auth/authenticator/verify").permitAll()
                        // Organisation auth (org-level, separate from platform auth).
                        // Platforms live at their own clean root origin: /{slug}/auth/*
                        .requestMatchers("/*/auth/login", "/*/auth/register",
                                "/*/auth/refresh", "/*/auth/logout", "/*/auth/delete-account").permitAll()
                        // Identifier-first sign-in, and the code a sign-in sent.
                        .requestMatchers(HttpMethod.POST, "/*/auth/identify", "/*/auth/login/code", "/*/auth/login/code/resend").permitAll()
                        // Login challenges (2FA / verify-at-next-login) are
                        // started by the server after a password check and
                        // completed on a public endpoint.
                        // What an organisation's sign-in offers, for login screens.
                        .requestMatchers(HttpMethod.GET, "/*/auth/options").permitAll()
                        // Public verification endpoints (OTP / magic link via
                        // nexxnotify): an unauthenticated user must be able to
                        // request, verify and consume a code or link.
                        .requestMatchers("/*/auth/verifications/request",
                                "/*/auth/verifications/verify").permitAll()
                        .requestMatchers(org.springframework.http.HttpMethod.GET,
                                "/*/auth/verifications/complete").permitAll()
                        .requestMatchers("/*/auth/password-reset/confirm").permitAll()
                        // Public slug suggestions for the register form (rate
                        // limited per IP); organisation suggestions enforce
                        // authentication in the service.
                        .requestMatchers(HttpMethod.GET, "/slug-suggestions").permitAll()
                        // Public verification keys for an organisation's tokens
                        .requestMatchers(HttpMethod.GET, "/*/organisations/*/keys").permitAll()
                        .requestMatchers(HttpMethod.GET, "/*/organisations/keys").permitAll()
                        // Public documentation context for context-aware API docs
                        .requestMatchers(HttpMethod.GET, "/*/organisations/*/docs/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/*/organisations/docs/**").permitAll()
                        // Organisation endpoints: any authenticated token (platform
                        // or org user); the fine-grained platform-role and
                        // org-permission gating happens at method level.
                        .requestMatchers("/*/organisations/**").authenticated()
                        // Log endpoints (read-only access for platform members).
                        .requestMatchers("/*/logs/**").authenticated()
                        // Opening an invitation link shows what it is for; answering
                        // it needs the invited account signed in.
                        .requestMatchers(HttpMethod.POST, "/invitations/preview").permitAll()
                        .requestMatchers(HttpMethod.POST, "/invitations/accept", "/invitations/decline").authenticated()
                        // Any signed-in account may create a platform; it becomes
                        // that platform's first super user.
                        .requestMatchers(HttpMethod.POST, "/platforms").authenticated()
                        // Own-account endpoints are open to any signed-in account,
                        // with or without platforms, so they must be matched
                        // before the platform management rules below.
                        .requestMatchers("/auth/me", "/auth/me/password", "/auth/me/two-factor",
                                "/auth/me/authenticator", "/auth/me/authenticator/**").authenticated()
                        // Leaving a platform is open to every member, whatever their role.
                        .requestMatchers(HttpMethod.DELETE, "/*/members/me").hasAnyRole("SUPER_USER", "READ_ONLY")
                        // Platform management endpoints at the platform's root origin
                        // /{slug} (platform details, members, invitations, ...): the
                        // role is the caller's membership in that platform.
                        .requestMatchers(HttpMethod.GET, "/*").hasAnyRole("SUPER_USER", "READ_ONLY")
                        .requestMatchers(HttpMethod.GET, "/*/**").hasAnyRole("SUPER_USER", "READ_ONLY")
                        .requestMatchers("/*/**").hasRole("SUPER_USER")
                        .anyRequest().authenticated())
                .addFilterBefore(systemFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(orgIdFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(orgJwtFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                // Last of the three: a present X-Client-Id always wins over a
                // bearer JWT (see ClientTokenFilter).
                .addFilterBefore(clientTokenFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    private org.springframework.security.web.AuthenticationEntryPoint entryPoint(ErrorResponseWriter writer, LogService logService) {
        return (request, response, authException) -> {
            try {
                String path = request.getRequestURI();
                logService.logEvent(LogLevel.WARN, LogCategory.SECURITY,
                        "UNAUTHENTICATED_ACCESS", "Authentication required",
                        null, null, null, "Path: " + path + " Reason: " + authException.getMessage(),
                        null, null);
            } catch (Exception ignored) {
                // Never let logging break the response
            }
            writer.write(response, org.springframework.http.HttpStatus.UNAUTHORIZED,
                    "Authentication required", request.getRequestURI());
        };
    }

    private org.springframework.security.web.access.AccessDeniedHandler accessDeniedHandler(ErrorResponseWriter writer, LogService logService) {
        return (request, response, accessDeniedException) -> {
            try {
                String path = request.getRequestURI();
                logService.logEvent(LogLevel.WARN, LogCategory.SECURITY,
                        "UNAUTHORIZED_ACCESS", "Insufficient permissions",
                        null, null, null, "Path: " + path + " Reason: " + accessDeniedException.getMessage(),
                        null, null);
            } catch (Exception ignored) {
                // Never let logging break the response
            }
            writer.write(response, org.springframework.http.HttpStatus.FORBIDDEN,
                    "Insufficient permissions", request.getRequestURI());
        };
    }
}

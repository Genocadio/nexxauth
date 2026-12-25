package com.nexxserve.nexxauth.security.web;

import com.nexxserve.nexxauth.util.ClientIps;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Reads the caller's country from the one header the operator's edge sets
 * ({@code app.request.country-header}, e.g. {@code CF-IPCountry} behind
 * Cloudflare). Unset, no header is trusted: any client can send these headers,
 * and a chosen country would fool new-location checks. Only set it when every
 * request reaches the app through that edge, which overwrites the header.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class TrustedCountryFilter extends OncePerRequestFilter {

    private static final Pattern COUNTRY = Pattern.compile("[A-Z]{2}");

    private final String header;

    public TrustedCountryFilter(@Value("${app.request.country-header:}") String header) {
        this.header = header == null ? "" : header.trim();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!header.isEmpty()) {
            String value = request.getHeader(header);
            String country = value == null ? null : value.trim().toUpperCase(Locale.ROOT);
            // "XX" / "T1" are edge placeholders for unknown and Tor.
            if (country != null && COUNTRY.matcher(country).matches() && !"XX".equals(country)) {
                request.setAttribute(ClientIps.COUNTRY_ATTRIBUTE, country);
            }
        }
        chain.doFilter(request, response);
    }
}

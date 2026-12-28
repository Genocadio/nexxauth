package com.nexxserve.nexxauth.security.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * The real client IP of requests the console forwards. The console proxies
 * its users' calls (Next.js rewrites and its owner API routes), so the server
 * would see only the console's address: one IP for every console user, in
 * rate limits, lockouts, code IP checks and logs. Trusting the console by its
 * address is not possible where it has none fixed (Vercel), and Next.js
 * passes the browser's own {@code X-Forwarded-For} through unchanged, so a
 * plain trusted-proxy rule would let users choose their IP.
 *
 * <p>Instead the console sends the IP it took from its own edge in
 * {@value #CLIENT_IP_HEADER}, together with the shared secret
 * ({@code app.proxy.console-secret}, env {@code NEXXAUTH_PROXY_SECRET}) in
 * {@value #SECRET_HEADER}. Only with the right secret does the request's
 * remote address become that IP; both headers are hidden from everything
 * after this filter. Runs before rate limiting, security and audit.
 *
 * <p>Without a configured secret, a request that a proxy forwarded (it
 * carries {@code X-Forwarded-Host}) is logged at most hourly per proxy IP,
 * so an operator sees that every console user shares that IP.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class ConsoleClientIpFilter extends OncePerRequestFilter {

    public static final String CLIENT_IP_HEADER = "X-Nexx-Client-IP";
    public static final String SECRET_HEADER = "X-Nexx-Proxy-Secret";

    private static final Logger log = LoggerFactory.getLogger(ConsoleClientIpFilter.class);
    private static final Pattern IP_LITERAL = Pattern.compile("^[0-9a-fA-F:.]{2,45}$");
    private static final Duration WARN_EVERY = Duration.ofHours(1);

    private final byte[] secret;
    private final Map<String, Instant> warned = new ConcurrentHashMap<>();

    public ConsoleClientIpFilter(@Value("${app.proxy.console-secret:}") String secret) {
        String trimmed = secret == null ? "" : secret.trim();
        this.secret = trimmed.isEmpty() ? null : trimmed.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String presented = request.getHeader(SECRET_HEADER);
        if (secret != null && presented != null
                && MessageDigest.isEqual(secret, presented.getBytes(StandardCharsets.UTF_8))) {
            String clientIp = ipLiteral(request.getHeader(CLIENT_IP_HEADER));
            chain.doFilter(clientIp == null ? hidden(request, request.getRemoteAddr()) : hidden(request, clientIp),
                    response);
            return;
        }
        if (secret == null && request.getHeader("X-Forwarded-Host") != null) {
            warnProxied(request.getRemoteAddr(), request.getHeader("X-Forwarded-Host"));
        }
        // An unproven claim is dropped, so nothing later can mistake it for the IP.
        chain.doFilter(presented != null || request.getHeader(CLIENT_IP_HEADER) != null
                ? hidden(request, request.getRemoteAddr()) : request, response);
    }

    private void warnProxied(String proxyIp, String forwardedHost) {
        Instant now = Instant.now();
        Instant last = warned.get(proxyIp);
        if (last != null && last.plus(WARN_EVERY).isAfter(now)) {
            return;
        }
        if (warned.size() > 1000) {
            warned.clear();
        }
        warned.put(proxyIp, now);
        log.warn("Requests for {} are forwarded by {} without the client's IP: every user behind it shares that IP "
                + "in rate limits, lockouts, code IP checks and logs. Set NEXXAUTH_PROXY_SECRET on the server and "
                + "the console (and CLIENT_IP_HEADER on the console).", forwardedHost, proxyIp);
    }

    /** {@code value} when it is a single IP literal, normalised; never resolves a name. */
    static String ipLiteral(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (!IP_LITERAL.matcher(trimmed).matches()) return null;
        try {
            return InetAddress.getByName(trimmed).getHostAddress().toLowerCase(Locale.ROOT);
        } catch (UnknownHostException e) {
            return null;
        }
    }

    /** The request with {@code remoteAddr} as its client and the two console headers hidden. */
    private static HttpServletRequest hidden(HttpServletRequest request, String remoteAddr) {
        return new HttpServletRequestWrapper(request) {
            @Override
            public String getRemoteAddr() {
                return remoteAddr;
            }

            @Override
            public String getRemoteHost() {
                return remoteAddr;
            }

            @Override
            public String getHeader(String name) {
                return isConsoleHeader(name) ? null : super.getHeader(name);
            }

            @Override
            public Enumeration<String> getHeaders(String name) {
                return isConsoleHeader(name) ? Collections.emptyEnumeration() : super.getHeaders(name);
            }

            @Override
            public Enumeration<String> getHeaderNames() {
                return Collections.enumeration(Collections.list(super.getHeaderNames()).stream()
                        .filter(n -> !isConsoleHeader(n)).toList());
            }
        };
    }

    private static boolean isConsoleHeader(String name) {
        return SECRET_HEADER.equalsIgnoreCase(name) || CLIENT_IP_HEADER.equalsIgnoreCase(name);
    }
}

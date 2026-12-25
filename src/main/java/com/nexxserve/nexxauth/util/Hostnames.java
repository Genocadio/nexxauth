package com.nexxserve.nexxauth.util;

import jakarta.servlet.http.HttpServletRequest;

import java.net.InetAddress;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Resolves a human-readable source domain for the client of a request, for the
 * session list:
 * <ol>
 *   <li>the {@code Origin} header's host when present (browser clients);</li>
 *   <li>otherwise the reverse-DNS name of the client IP (server and mobile
 *       clients), or {@code null} when there is none.</li>
 * </ol>
 * Reverse DNS can hang on a slow resolver, so the lookup runs on a small
 * daemon pool and is abandoned after {@value #LOOKUP_TIMEOUT_SECONDS}s.
 */
public final class Hostnames {

    private static final long LOOKUP_TIMEOUT_SECONDS = 3;

    private static final ExecutorService LOOKUP_POOL = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "rdns-lookup");
        t.setDaemon(true);
        return t;
    });

    private Hostnames() {
    }

    /** Source domain: the Origin host, else reverse DNS of {@code resolvedIp}. */
    public static String resolve(HttpServletRequest request, String resolvedIp) {
        String origin = request.getHeader("Origin");
        if (origin != null && !origin.isBlank()) {
            String host = origin.replaceFirst("^[a-zA-Z][a-zA-Z0-9+.-]*://", "")
                    .replaceFirst("/.*$", "")
                    .trim();
            if (!host.isEmpty()) return host;
        }
        return reverseLookup(resolvedIp);
    }

    /** Reverse DNS name of {@code ipAddress}, or null (no name, failure or timeout). */
    public static String reverseLookup(String ipAddress) {
        if (ipAddress == null || ipAddress.isBlank()) return null;
        try {
            return CompletableFuture.supplyAsync(() -> lookup(ipAddress), LOOKUP_POOL)
                    .get(LOOKUP_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String lookup(String ipAddress) {
        try {
            String host = InetAddress.getByName(ipAddress).getHostName();
            // getHostName() answers with the IP literal when there is no name.
            return host == null || host.isEmpty() || host.equals(ipAddress) ? null : host;
        } catch (Exception e) {
            return null;
        }
    }
}

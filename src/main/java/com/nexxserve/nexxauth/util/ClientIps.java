package com.nexxserve.nexxauth.util;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Resolves the client IP for rate limiting and audit logging.
 *
 * <p>The IP is always {@link HttpServletRequest#getRemoteAddr()}. Behind a
 * proxy (Heroku router, the console's Next.js proxy, a load balancer) the
 * embedded Tomcat's {@code RemoteIpValve} ({@code server.forward-headers-strategy=native})
 * has already replaced it with the real client: it walks
 * {@code X-Forwarded-For} from the right, skipping only hops from trusted
 * proxies ({@code server.tomcat.remoteip.internal-proxies}, private ranges by
 * default), so a client cannot choose its own IP by sending a fake
 * left-hand entry. Reading the raw header here (as this class used to, taking
 * the leftmost entry) would undo exactly that protection.
 */
public final class ClientIps {

    private ClientIps() {
    }

    public static String resolve(HttpServletRequest request) {
        return request.getRemoteAddr();
    }


    public static String resolveCountry(HttpServletRequest request) {
        if (request == null) return null;
        String[] headers = {"CF-IPCountry", "X-Vercel-IP-Country", "X-Country-Code", "X-Geo-Country", "CloudFront-Viewer-Country"};
        for (String h : headers) {
            String v = request.getHeader(h);
            if (v != null && !v.isBlank() && !"XX".equalsIgnoreCase(v.trim())) {
                return v.trim().toUpperCase();
            }
        }
        return null;
    }
}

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

    /** The caller's country, set by {@code TrustedCountryFilter} from the operator's edge header. */
    public static final String COUNTRY_ATTRIBUTE = ClientIps.class.getName() + ".country";

    /**
     * The ISO country the operator's edge reported, or null. Raw request
     * headers are never read here: a client could send any country.
     */
    public static String resolveCountry(HttpServletRequest request) {
        if (request == null) return null;
        return request.getAttribute(COUNTRY_ATTRIBUTE) instanceof String country ? country : null;
    }
}

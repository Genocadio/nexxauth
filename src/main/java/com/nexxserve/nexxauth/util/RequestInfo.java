package com.nexxserve.nexxauth.util;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Who is calling, as far as the request tells: client IP, user agent, source
 * hostname and country (from a trusted edge header). Built once per request
 * by the controller and passed to auth flows instead of four loose strings.
 */
public record RequestInfo(String ip, String userAgent, String hostname, String countryCode) {

    public static RequestInfo of(HttpServletRequest request) {
        String ip = ClientIps.resolve(request);
        return new RequestInfo(ip, request.getHeader("User-Agent"),
                Hostnames.resolve(request, ip), ClientIps.resolveCountry(request));
    }
}

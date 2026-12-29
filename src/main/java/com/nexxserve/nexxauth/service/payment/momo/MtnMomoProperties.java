package com.nexxserve.nexxauth.service.payment.momo;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Deployment settings for the MTN MoMo provider ({@code app.nexxpay.momo.*}).
 * The keys themselves are set in the console, not here.
 *
 * @param baseUrls         the only MTN API addresses keys may point at (sandbox first); a
 *                         tenant's own keys can never send NexxPay elsewhere
 * @param connectTimeoutMs how long to wait for a connection to MTN
 * @param readTimeoutMs    how long to wait for MTN's answer; past it the outcome is unknown and
 *                         the payment is checked later
 */
@ConfigurationProperties("app.nexxpay.momo")
public record MtnMomoProperties(List<String> baseUrls, Integer connectTimeoutMs, Integer readTimeoutMs) {

    public MtnMomoProperties {
        baseUrls = baseUrls == null || baseUrls.isEmpty()
                ? List.of("https://sandbox.momodeveloper.mtn.com", "https://momoapi.momo.africa",
                        "https://proxy.momoapi.mtn.com")
                : List.copyOf(baseUrls);
        connectTimeoutMs = connectTimeoutMs == null ? 3_000 : connectTimeoutMs;
        readTimeoutMs = readTimeoutMs == null ? 15_000 : readTimeoutMs;
    }
}

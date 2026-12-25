package com.nexxserve.nexxauth.service.organisation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;

/**
 * Checks passwords against the HaveIBeenPwned Pwned Passwords k-anonymity API.
 * Only the first 5 chars of the SHA-1 hash are sent; the full password never leaves the server.
 * Network errors are logged and treated as "not breached" (fail open), so an
 * outage of the external service never blocks sign-up or password changes.
 *
 * <p>{@code app.password.breached-check.enabled=false} switches the lookup off
 * for the whole deployment (offline environments, tests); the per-organisation
 * setting then has no effect.
 */
@Component
public class BreachedPasswordChecker {

    private final boolean enabled;

    public BreachedPasswordChecker(
            @org.springframework.beans.factory.annotation.Value("${app.password.breached-check.enabled:true}")
            boolean enabled) {
        this.enabled = enabled;
    }

    private static final Logger log = LoggerFactory.getLogger(BreachedPasswordChecker.class);
    private static final String HIBP_RANGE_URL = "https://api.pwnedpasswords.com/range/";
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    public boolean isBreached(String rawPassword) {
        if (!enabled || rawPassword == null || rawPassword.isBlank()) return false;
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            byte[] digest = sha1.digest(rawPassword.getBytes(StandardCharsets.UTF_8));
            String hex = HexFormat.of().withUpperCase().formatHex(digest);
            String prefix = hex.substring(0, 5);
            String suffix = hex.substring(5);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(HIBP_RANGE_URL + prefix))
                    .timeout(Duration.ofSeconds(3))
                    .header("Add-Padding", "true")
                    .header("User-Agent", "nexxauth-password-policy")
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                log.warn("HIBP range check returned status {}; skipping breached-password block", response.statusCode());
                return false; // fail open on upstream issues
            }
            for (String line : response.body().split("\\R")) {
                int colon = line.indexOf(':');
                if (colon <= 0) continue;
                String hashSuffix = line.substring(0, colon).trim().toUpperCase();
                if (suffix.equals(hashSuffix)) {
                    String countStr = line.substring(colon + 1).trim();
                    try {
                        int count = Integer.parseInt(countStr);
                        return count > 0;
                    } catch (NumberFormatException ignored) {
                        return true;
                    }
                }
            }
            return false;
        } catch (Exception e) {
            log.warn("Breached password check failed; allowing password (fail-open): {}", e.toString());
            return false;
        }
    }
}

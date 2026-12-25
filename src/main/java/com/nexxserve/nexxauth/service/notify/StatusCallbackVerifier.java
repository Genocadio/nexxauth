package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.exception.UnauthorizedException;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

/**
 * Checks that a status callback really comes from nexxnotify:
 * {@code X-Nexxnotify-Signature: v1=<hex HMAC-SHA256(secret, timestamp + "." + body)>}
 * over the exact body bytes, with {@code X-Nexxnotify-Timestamp} (Unix seconds)
 * no more than 5 minutes off. Several {@code v1=} values (comma-separated) and
 * several configured secrets let either side rotate the secret without a gap.
 */
@Component
public class StatusCallbackVerifier {

    static final Duration TOLERANCE = Duration.ofMinutes(5);

    private final List<byte[]> secrets;

    public StatusCallbackVerifier(DeliveryStatusProperties properties) {
        this.secrets = Arrays.stream(properties.callbackSecret().split(","))
                .map(String::trim)
                .filter(secret -> !secret.isEmpty())
                .map(secret -> secret.getBytes(StandardCharsets.UTF_8))
                .toList();
    }

    /**
     * @throws ResourceNotFoundException when callbacks are not configured
     * @throws UnauthorizedException     when the signature or timestamp is wrong
     */
    public void verify(String timestamp, String signatureHeader, byte[] body, Instant now) {
        if (secrets.isEmpty()) {
            throw new ResourceNotFoundException("Not found");
        }
        if (timestamp == null || signatureHeader == null || !isFresh(timestamp, now)) {
            throw new UnauthorizedException("Invalid callback signature");
        }
        for (String part : signatureHeader.split(",")) {
            String candidate = part.trim();
            if (candidate.startsWith("v1=") && matchesAnySecret(timestamp, body, candidate.substring(3))) {
                return;
            }
        }
        throw new UnauthorizedException("Invalid callback signature");
    }

    /** {@code v1=<hex>} for {@code body} sent at {@code timestamp}; what nexxnotify must send. */
    public static String sign(byte[] secret, String timestamp, byte[] body) {
        return "v1=" + HexFormat.of().formatHex(hmac(secret, timestamp, body));
    }

    private boolean matchesAnySecret(String timestamp, byte[] body, String hex) {
        byte[] given;
        try {
            given = HexFormat.of().parseHex(hex);
        } catch (IllegalArgumentException malformed) {
            return false;
        }
        return secrets.stream().anyMatch(secret -> MessageDigest.isEqual(hmac(secret, timestamp, body), given));
    }

    private static boolean isFresh(String timestamp, Instant now) {
        try {
            Instant sent = Instant.ofEpochSecond(Long.parseLong(timestamp.trim()));
            return Duration.between(sent, now).abs().compareTo(TOLERANCE) <= 0;
        } catch (NumberFormatException | java.time.DateTimeException malformed) {
            return false;
        }
    }

    private static byte[] hmac(byte[] secret, String timestamp, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
            return mac.doFinal(body);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }
}

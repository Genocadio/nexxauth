package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.exception.UnauthorizedException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Only nexxnotify, signing the exact body recently, gets a report in. */
class StatusCallbackVerifierTest {

    private static final byte[] BODY = "{\"send_id\":\"s-1\"}".getBytes(StandardCharsets.UTF_8);
    private static final byte[] SECRET = "secret-one".getBytes(StandardCharsets.UTF_8);
    private static final Instant NOW = Instant.parse("2026-12-25T10:00:00Z");
    private static final String TS = String.valueOf(NOW.getEpochSecond());

    private final StatusCallbackVerifier verifier = verifier("secret-one");

    @Test
    void aFreshSignatureOverTheExactBodyIsAccepted() {
        assertThatCode(() -> verifier.verify(TS, StatusCallbackVerifier.sign(SECRET, TS, BODY), BODY, NOW))
                .doesNotThrowAnyException();
    }

    @Test
    void anythingElseIsRefused() {
        String good = StatusCallbackVerifier.sign(SECRET, TS, BODY);
        byte[] tampered = "{\"send_id\":\"s-2\"}".getBytes(StandardCharsets.UTF_8);
        String old = String.valueOf(NOW.minus(Duration.ofMinutes(6)).getEpochSecond());
        assertRefused(TS, good, tampered);
        assertRefused(old, StatusCallbackVerifier.sign(SECRET, old, BODY), BODY);
        assertRefused(TS, StatusCallbackVerifier.sign("other".getBytes(StandardCharsets.UTF_8), TS, BODY), BODY);
        assertRefused(TS, "v1=zz", BODY);
        assertRefused(TS, null, BODY);
        assertRefused(null, good, BODY);
        assertRefused("not-a-number", good, BODY);
    }

    @Test
    void secretsRotateWithoutAGap() {
        StatusCallbackVerifier rotating = verifier("secret-two, secret-one");
        String twoSignatures = "v1=00ff, " + StatusCallbackVerifier.sign(SECRET, TS, BODY);
        assertThatCode(() -> rotating.verify(TS, twoSignatures, BODY, NOW)).doesNotThrowAnyException();
    }

    @Test
    void withoutASecretTheEndpointDoesNotExist() {
        assertThatThrownBy(() -> verifier(" ").verify(TS, "v1=00", BODY, NOW))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private void assertRefused(String timestamp, String signature, byte[] body) {
        assertThatThrownBy(() -> verifier.verify(timestamp, signature, body, NOW))
                .isInstanceOf(UnauthorizedException.class);
    }

    private static StatusCallbackVerifier verifier(String secrets) {
        return new StatusCallbackVerifier(new DeliveryStatusProperties(secrets, true, Duration.ofHours(24)));
    }
}

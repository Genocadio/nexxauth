package com.nexxserve.nexxauth.security;

import java.time.Duration;
import com.nexxserve.nexxauth.security.jwt.JwtProperties;
import com.nexxserve.nexxauth.security.jwt.SigningKeyCipher;
import com.nexxserve.nexxauth.security.jwt.TokenKeys;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.client.RestClient;

import java.security.GeneralSecurityException;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecurityHardeningUnitTest {

    private static final String SECRET = Base64.getEncoder().encodeToString(
            "unit-test-secret-of-at-least-thirty-two-bytes".getBytes());

    private static TokenKeys tokenKeys(String secret) {
        return new TokenKeys(new JwtProperties(secret, "nexxauth", Duration.ofMinutes(15), Duration.ofDays(7)), new MockEnvironment());
    }

    // --- SigningKeyCipher ---------------------------------------------------

    @Test
    void cipherRoundTripsAndBindsTheKid() throws Exception {
        SigningKeyCipher cipher = new SigningKeyCipher("", tokenKeys(SECRET));
        String sealed = cipher.encrypt("private-key-der-base64", "kid-1");
        assertThat(sealed).startsWith("enc:v2:").doesNotContain("private-key-der-base64");
        assertThat(cipher.decrypt(sealed, "kid-1")).isEqualTo("private-key-der-base64");
        // Copied onto another key row: refused.
        assertThatThrownBy(() -> cipher.decrypt(sealed, "kid-2")).isInstanceOf(GeneralSecurityException.class);
        // Two encryptions of the same key differ (fresh IV).
        assertThat(cipher.encrypt("x", "k")).isNotEqualTo(cipher.encrypt("x", "k"));
    }

    @Test
    void cipherPassesLegacyPlaintextThroughAndRejectsAnotherKey() throws Exception {
        SigningKeyCipher cipher = new SigningKeyCipher("", tokenKeys(SECRET));
        assertThat(cipher.decrypt("legacyplain", "kid")).isEqualTo("legacyplain");

        String other = Base64.getEncoder().encodeToString(new byte[32]);
        SigningKeyCipher dedicated = new SigningKeyCipher(other, tokenKeys(SECRET));
        String sealed = dedicated.encrypt("secret", "kid");
        assertThatThrownBy(() -> cipher.decrypt(sealed, "kid")).isInstanceOf(GeneralSecurityException.class);
    }

    @Test
    void cipherRefusesAMalformedDedicatedKey() {
        assertThatThrownBy(() -> new SigningKeyCipher("c2hvcnQ=", tokenKeys(SECRET)))
                .isInstanceOf(IllegalStateException.class);
    }

    // --- UnauthenticatedLogThrottle ------------------------------------------

    @Test
    void throttlePersistsOnlyASamplePerSource() {
        UnauthenticatedLogThrottle throttle = new UnauthenticatedLogThrottle();
        int allowed = 0;
        for (int i = 0; i < 100; i++) {
            if (throttle.allow("invalid_token")) allowed++;
        }
        assertThat(allowed).isEqualTo(UnauthenticatedLogThrottle.PER_SOURCE_PER_MINUTE);
        // Another kind of event has its own budget.
        assertThat(throttle.allow("client_failure")).isTrue();
    }

    // --- SecurityAlerts ------------------------------------------------------

    @Test
    void alertsFireOnceForImmediateEventsAndOnBursts() {
        SecurityAlerts alerts = new SecurityAlerts(RestClient.builder(), "");
        alerts.onEvent("ORG_TOKEN_REUSE", "acme", "family 1");
        alerts.onEvent("ORG_TOKEN_REUSE", "acme", "family 2");    // same alert, not repeated
        assertThat(alerts.raisedCount()).isEqualTo(1);

        alerts.onEvent("ORG_LOGIN_SUCCESS", "acme", null);         // not watched
        for (int i = 0; i < SecurityAlerts.LOCKOUT_BURST - 1; i++) {
            alerts.onEvent("ACCOUNT_LOCKED", "acme", null);
        }
        assertThat(alerts.raisedCount()).isEqualTo(1);
        alerts.onEvent("ACCOUNT_LOCKED", "acme", null);            // burst reached
        assertThat(alerts.raisedCount()).isEqualTo(2);
        alerts.onEvent("ACCOUNT_LOCKED", "acme", null);            // still the same burst
        assertThat(alerts.raisedCount()).isEqualTo(2);
    }
}

package com.nexxserve.nexxauth.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class TotpTest {

    /** RFC 6238 appendix B, SHA-1, last 6 digits. */
    private static final byte[] RFC_SECRET = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

    @Test
    void codesMatchTheRfcVectors() {
        assertThat(Totp.code(RFC_SECRET, Totp.stepAt(59))).isEqualTo("287082");
        assertThat(Totp.code(RFC_SECRET, Totp.stepAt(1111111109))).isEqualTo("081804");
        assertThat(Totp.code(RFC_SECRET, Totp.stepAt(2000000000))).isEqualTo("279037");
    }

    @Test
    void base32RoundTripsAndMatchesTheRfcExample() {
        assertThat(Totp.base32("foobar".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MZXW6YTBOI");
        assertThat(Totp.fromBase32("MZXW6YTBOI")).isEqualTo("foobar".getBytes(StandardCharsets.US_ASCII));
        assertThat(Totp.fromBase32(Totp.base32(RFC_SECRET))).isEqualTo(RFC_SECRET);
    }

    @Test
    void aCodeIsAcceptedNearItsTimeAndOnlyOnce() {
        long now = 1111111109;
        String code = Totp.code(RFC_SECRET, Totp.stepAt(now));
        assertThat(Totp.match(RFC_SECRET, code, now + 30, null)).hasValue(Totp.stepAt(now));
        assertThat(Totp.match(RFC_SECRET, code, now + 90, null)).isEmpty();
        assertThat(Totp.match(RFC_SECRET, code, now, Totp.stepAt(now))).isEmpty();
        assertThat(Totp.match(RFC_SECRET, "12345", now, null)).isEmpty();
    }
}

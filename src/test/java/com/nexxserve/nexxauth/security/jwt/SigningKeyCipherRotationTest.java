package com.nexxserve.nexxauth.security.jwt;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Rotating the encryption key: old values stay readable until resealed with the new key. */
class SigningKeyCipherRotationTest {

    private static final String OLD = Base64.getEncoder().encodeToString(filled(1));
    private static final String NEW = Base64.getEncoder().encodeToString(filled(2));
    private static final TokenKeys TOKEN_KEYS = new TokenKeys(new JwtProperties(
            Base64.getEncoder().encodeToString("rotation-test-secret-of-at-least-thirty-two-bytes".getBytes()),
            "nexxauth", Duration.ofMinutes(15),
            Duration.ofDays(7)), new MockEnvironment());

    @Test
    void aPreviousKeyStillOpensValuesUntilTheyAreResealed() throws Exception {
        String sealed = new SigningKeyCipher(OLD, "", TOKEN_KEYS).encrypt("secret", "kid-1");
        SigningKeyCipher rotated = new SigningKeyCipher(NEW, OLD, TOKEN_KEYS);

        assertThat(rotated.isCurrent(sealed)).isFalse();
        assertThat(rotated.decrypt(sealed, "kid-1")).isEqualTo("secret");
        String resealed = rotated.reseal(sealed, "kid-1");
        assertThat(rotated.isCurrent(resealed)).isTrue();
        assertThat(new SigningKeyCipher(NEW, "", TOKEN_KEYS).decrypt(resealed, "kid-1")).isEqualTo("secret");
    }

    @Test
    void duringATwoStepRotationOldAndNewInstancesReadEachOther() throws Exception {
        // Step 1 is everywhere (new key readable); step 2 is rolling out.
        SigningKeyCipher stepOne = new SigningKeyCipher(OLD, NEW, TOKEN_KEYS);
        SigningKeyCipher stepTwo = new SigningKeyCipher(NEW, OLD, TOKEN_KEYS);

        String resealedByNewInstance = stepTwo.reseal(stepOne.encrypt("secret", "kid-1"), "kid-1");
        assertThat(stepOne.decrypt(resealedByNewInstance, "kid-1")).isEqualTo("secret");
        assertThat(stepTwo.decrypt(stepOne.encrypt("other", "kid-2"), "kid-2")).isEqualTo("other");
        // Step 1 only adds a readable key: it still writes with the old one.
        assertThat(stepOne.isCurrent(stepOne.encrypt("x", "k"))).isTrue();
        assertThat(stepTwo.isCurrent(stepOne.encrypt("x", "k"))).isFalse();
    }

    @Test
    void skippingTheFirstStepLeavesOldInstancesUnableToRead() throws Exception {
        String resealed = new SigningKeyCipher(NEW, OLD, TOKEN_KEYS).encrypt("secret", "kid-1");
        assertThatThrownBy(() -> new SigningKeyCipher(OLD, "", TOKEN_KEYS).decrypt(resealed, "kid-1"))
                .isInstanceOf(GeneralSecurityException.class);
    }

    @Test
    void aDroppedKeyNoLongerOpensAnything() {
        String sealed = new SigningKeyCipher(OLD, "", TOKEN_KEYS).encrypt("secret", "kid-1");
        assertThatThrownBy(() -> new SigningKeyCipher(NEW, "", TOKEN_KEYS).decrypt(sealed, "kid-1"))
                .isInstanceOf(GeneralSecurityException.class)
                .hasMessageContaining("not configured");
    }

    @Test
    void valuesSealedWithTheJwtDerivedKeyStayReadableAfterMovingToADedicatedKey() throws Exception {
        String sealed = new SigningKeyCipher("", "", TOKEN_KEYS).encrypt("secret", "kid-1");
        SigningKeyCipher dedicated = new SigningKeyCipher(NEW, "", TOKEN_KEYS);
        assertThat(dedicated.isCurrent(sealed)).isFalse();
        assertThat(dedicated.decrypt(sealed, "kid-1")).isEqualTo("secret");
    }

    @Test
    void theOlderFormatWithoutAKeyIdIsTriedWithEveryReadableKey() throws Exception {
        String v2 = new SigningKeyCipher(OLD, "", TOKEN_KEYS).encrypt("secret", "kid-1");
        String v1 = "enc:v1:" + v2.substring(v2.indexOf(':', "enc:v2:".length()) + 1);
        SigningKeyCipher rotated = new SigningKeyCipher(NEW, OLD, TOKEN_KEYS);
        assertThat(rotated.decrypt(v1, "kid-1")).isEqualTo("secret");
        assertThat(rotated.isCurrent(v1)).isFalse();
        assertThatThrownBy(() -> rotated.decrypt(v1, "kid-2")).isInstanceOf(GeneralSecurityException.class);
    }

    private static byte[] filled(int value) {
        byte[] bytes = new byte[32];
        java.util.Arrays.fill(bytes, (byte) value);
        return bytes;
    }
}

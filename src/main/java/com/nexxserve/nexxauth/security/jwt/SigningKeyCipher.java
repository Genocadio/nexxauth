package com.nexxserve.nexxauth.security.jwt;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Encrypts organisation private signing keys at rest (AES-256-GCM), so a
 * database dump or backup alone cannot mint tokens for any organisation.
 *
 * <p>The key is {@code app.signing-keys.encryption-key}
 * ({@code SIGNING_KEY_ENCRYPTION_KEY}, base64, 32 bytes). When unset it is
 * derived from the JWT secret, which already lives only in the environment.
 * A dedicated key is better: it can be kept away from systems that only need
 * the JWT secret. If the key changes, stored private keys cannot be read any
 * more; the organisation's active key is then replaced automatically (public
 * keys are not encrypted, so issued tokens keep verifying).
 *
 * <p>Format: {@code enc:v1:} + base64(12-byte IV || ciphertext+tag). The
 * key's {@code kid} is bound as associated data, so a ciphertext copied onto
 * another key row does not decrypt. Values without the prefix are legacy
 * plaintext and are returned as-is.
 */
@Component
public class SigningKeyCipher {

    private static final Logger log = LoggerFactory.getLogger(SigningKeyCipher.class);
    static final String PREFIX = "enc:v1:";
    private static final String DERIVATION_LABEL = "nexxauth/signing-key-encryption/v1";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec key;

    public SigningKeyCipher(@Value("${app.signing-keys.encryption-key:}") String configured, TokenKeys tokenKeys) {
        byte[] material;
        if (configured == null || configured.isBlank()) {
            material = tokenKeys.derivedKey(DERIVATION_LABEL);
            log.info("Signing keys are encrypted with a key derived from JWT_SECRET; "
                    + "set SIGNING_KEY_ENCRYPTION_KEY for a dedicated one");
        } else {
            try {
                material = Base64.getDecoder().decode(configured.trim());
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException("SIGNING_KEY_ENCRYPTION_KEY must be base64", e);
            }
            if (material.length != 32) {
                throw new IllegalStateException("SIGNING_KEY_ENCRYPTION_KEY must decode to exactly 32 bytes");
            }
        }
        this.key = new SecretKeySpec(material, "AES");
    }

    public static boolean isEncrypted(String stored) {
        return stored != null && stored.startsWith(PREFIX);
    }

    public String encrypt(String plaintext, String kid) {
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(kid.getBytes(StandardCharsets.UTF_8));
            byte[] sealed = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return PREFIX + Base64.getEncoder().encodeToString(
                    ByteBuffer.allocate(iv.length + sealed.length).put(iv).put(sealed).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to encrypt signing key", e);
        }
    }

    /** @throws GeneralSecurityException when the value was sealed with another
     * key, for another kid, or was tampered with. */
    public String decrypt(String stored, String kid) throws GeneralSecurityException {
        if (!isEncrypted(stored)) {
            return stored;
        }
        byte[] blob;
        try {
            blob = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
        } catch (IllegalArgumentException e) {
            throw new GeneralSecurityException("Malformed encrypted signing key", e);
        }
        if (blob.length <= IV_BYTES) {
            throw new GeneralSecurityException("Malformed encrypted signing key");
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, blob, 0, IV_BYTES));
        cipher.updateAAD(kid.getBytes(StandardCharsets.UTF_8));
        byte[] plain = cipher.doFinal(blob, IV_BYTES, blob.length - IV_BYTES);
        return new String(plain, StandardCharsets.UTF_8);
    }
}

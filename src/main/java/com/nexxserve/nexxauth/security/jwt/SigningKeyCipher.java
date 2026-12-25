package com.nexxserve.nexxauth.security.jwt;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Encrypts secrets at rest (AES-256-GCM): organisation private signing keys
 * and tenants' own payment-provider credentials, so a database dump or backup
 * alone opens neither.
 *
 * <p><b>Keys.</b> The current key is {@code app.signing-keys.encryption-key}
 * ({@code SIGNING_KEY_ENCRYPTION_KEY}, base64, 32 bytes); unset, it is derived
 * from the JWT secret. {@code app.signing-keys.previous-encryption-keys}
 * ({@code SIGNING_KEY_PREVIOUS_ENCRYPTION_KEYS}, comma-separated) lists keys
 * that may still be read. The JWT-derived key is always readable too, so moving
 * from it to a dedicated key loses nothing. To rotate: set the new key, move the
 * old one to the previous list, restart (every value is resealed with the new
 * key at start-up, see {@code EncryptionKeyRotation}), then drop the old key.
 *
 * <p><b>Format.</b> {@code enc:v2:<keyId>:} + base64(12-byte IV ||
 * ciphertext+tag), where {@code keyId} is a fingerprint of the key (never the
 * key). The caller's associated data (a key's {@code kid}, a tenant and method)
 * is bound in, so a value copied onto another row does not open. {@code enc:v1:}
 * values (no key id) are tried with every readable key. Values without a prefix
 * are legacy plaintext and are returned as-is.
 */
@Component
public class SigningKeyCipher {

    private static final Logger log = LoggerFactory.getLogger(SigningKeyCipher.class);
    static final String PREFIX_V1 = "enc:v1:";
    static final String PREFIX_V2 = "enc:v2:";
    private static final String DERIVATION_LABEL = "nexxauth/signing-key-encryption/v1";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private record Key(String id, SecretKeySpec spec) {
    }

    private final Key current;
    /** Every readable key by id, the current one first. */
    private final Map<String, Key> readable = new LinkedHashMap<>();

    public SigningKeyCipher(String configured, TokenKeys tokenKeys) {
        this(configured, "", tokenKeys);
    }

    @Autowired
    public SigningKeyCipher(@Value("${app.signing-keys.encryption-key:}") String configured,
                            @Value("${app.signing-keys.previous-encryption-keys:}") String previous,
                            TokenKeys tokenKeys) {
        Key derived = tokenKeys == null ? null : key(tokenKeys.derivedKey(DERIVATION_LABEL));
        if (configured == null || configured.isBlank()) {
            if (derived == null) {
                throw new IllegalStateException("SIGNING_KEY_ENCRYPTION_KEY is required");
            }
            current = derived;
            log.info("Secrets at rest are encrypted with a key derived from JWT_SECRET; "
                    + "set SIGNING_KEY_ENCRYPTION_KEY for a dedicated one");
        } else {
            current = key(decode(configured, "SIGNING_KEY_ENCRYPTION_KEY"));
        }
        readable.put(current.id(), current);
        if (previous != null && !previous.isBlank()) {
            for (String old : previous.split(",")) {
                if (!old.isBlank()) {
                    Key key = key(decode(old, "SIGNING_KEY_PREVIOUS_ENCRYPTION_KEYS"));
                    readable.putIfAbsent(key.id(), key);
                }
            }
        }
        if (derived != null) {
            readable.putIfAbsent(derived.id(), derived);
        }
    }

    public static boolean isEncrypted(String stored) {
        return stored != null && (stored.startsWith(PREFIX_V1) || stored.startsWith(PREFIX_V2));
    }

    /** Whether {@code stored} is sealed with the current key (false for plaintext or an older key). */
    public boolean isCurrent(String stored) {
        return stored != null && stored.startsWith(PREFIX_V2 + current.id() + ":");
    }

    public String encrypt(String plaintext, String associatedData) {
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, current.spec(), new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
            byte[] sealed = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return PREFIX_V2 + current.id() + ":" + Base64.getEncoder().encodeToString(
                    ByteBuffer.allocate(iv.length + sealed.length).put(iv).put(sealed).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to encrypt a secret", e);
        }
    }

    /** @throws GeneralSecurityException when no readable key opens it, it is
     * bound to other associated data, or it was tampered with. */
    public String decrypt(String stored, String associatedData) throws GeneralSecurityException {
        if (stored != null && stored.startsWith(PREFIX_V2)) {
            String rest = stored.substring(PREFIX_V2.length());
            int colon = rest.indexOf(':');
            Key key = colon < 0 ? null : readable.get(rest.substring(0, colon));
            if (key == null) {
                throw new GeneralSecurityException("Sealed with an encryption key that is not configured");
            }
            return open(key, rest.substring(colon + 1), associatedData);
        }
        if (stored == null || !stored.startsWith(PREFIX_V1)) {
            return stored;
        }
        GeneralSecurityException last = null;
        for (Key key : readable.values()) {
            try {
                return open(key, stored.substring(PREFIX_V1.length()), associatedData);
            } catch (GeneralSecurityException e) {
                last = e;
            }
        }
        throw last;
    }

    /** {@code stored} sealed again with the current key. */
    public String reseal(String stored, String associatedData) throws GeneralSecurityException {
        return encrypt(decrypt(stored, associatedData), associatedData);
    }

    private static String open(Key key, String encoded, String associatedData) throws GeneralSecurityException {
        byte[] blob;
        try {
            blob = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException e) {
            throw new GeneralSecurityException("Malformed encrypted value", e);
        }
        if (blob.length <= IV_BYTES) {
            throw new GeneralSecurityException("Malformed encrypted value");
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key.spec(), new GCMParameterSpec(TAG_BITS, blob, 0, IV_BYTES));
        cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
        return new String(cipher.doFinal(blob, IV_BYTES, blob.length - IV_BYTES), StandardCharsets.UTF_8);
    }

    private static Key key(byte[] material) {
        try {
            byte[] fingerprint = MessageDigest.getInstance("SHA-256").digest(material);
            return new Key(HexFormat.of().formatHex(fingerprint, 0, 6), new SecretKeySpec(material, "AES"));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static byte[] decode(String configured, String name) {
        byte[] material;
        try {
            material = Base64.getDecoder().decode(configured.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(name + " must be base64", e);
        }
        if (material.length != 32) {
            throw new IllegalStateException(name + " must decode to exactly 32 bytes");
        }
        return material;
    }
}

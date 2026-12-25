package com.nexxserve.nexxauth.security.client;

import com.nexxserve.nexxauth.util.Hashes;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Generation and hashing of client static tokens. Tokens are long-lived opaque
 * secrets generated server-side and shown exactly once; only the SHA-256 hash
 * is persisted, so a database leak does not expose usable tokens.
 */
public final class ClientTokens {

    private static final SecureRandom RANDOM = new SecureRandom();

    private ClientTokens() {
    }

    /** A fresh opaque client key, e.g. {@code cli_abCd...} (32 random bytes, URL-safe base64). */
    public static String generateKey() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return "cli_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** A fresh opaque token, e.g. {@code nx_abCd...} (32 random bytes, URL-safe base64). */
    public static String generate() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return "nx_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** SHA-256 hex digest of a token (the stored form). */
    public static String hash(String token) {
        return Hashes.sha256Hex(token);
    }

    /** Constant-time comparison of a presented token against the stored hash. */
    public static boolean matches(String presented, String storedHash) {
        if (storedHash == null || storedHash.isBlank()) {
            return false;
        }
        try {
            return MessageDigest.isEqual(Hashes.sha256(presented), HexFormat.of().parseHex(storedHash));
        } catch (IllegalArgumentException malformedStoredHash) {
            return false;
        }
    }

}

package com.nexxserve.nexxauth.security.jwt;

import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

/**
 * The HMAC keys of every symmetric token nexxauth issues, all derived from
 * {@code app.jwt.secret} ({@code JWT_SECRET}).
 *
 * <p>Each token type gets its own key so that a token of one kind can never be
 * verified as another, even if their claims happened to line up:
 * <ul>
 *   <li>platform access tokens use the secret itself (unchanged, so existing
 *       console sessions survive the upgrade);</li>
 *   <li>organisation action tokens and login-challenge tokens use keys derived
 *       as {@code HMAC-SHA256(secret, label)} with a distinct label each;</li>
 *   <li>system owner access tokens use their own derived key too.</li>
 * </ul>
 *
 * <p>Startup fails when the secret is shorter than 256 bits, or when the
 * committed development secret is used under the {@code prod} profile: the
 * dev value is public, so it would let anyone forge super-user tokens.
 */
@Component
public class TokenKeys {

    /** The development fallback committed in application.properties. */
    static final String DEV_SECRET = "D+yhh+rCq+euXn/UxUHgZoyY7zepQgF3CvJBQAPiRYPJpaIBqQ4Evl2DdXwnGTGe";

    private static final int MIN_SECRET_BYTES = 32;
    private static final String ACTION_LABEL = "nexxauth/org-action-token/v1";
    private static final String CHALLENGE_LABEL = "nexxauth/org-login-challenge/v1";
    private static final String SYSTEM_OWNER_LABEL = "nexxauth/system-owner-access/v1";

    private final SecretKey platformAccessKey;
    private final SecretKey actionTokenKey;
    private final SecretKey loginChallengeKey;
    private final SecretKey systemOwnerKey;
    private final byte[] secretMaterial;

    public TokenKeys(JwtProperties properties, Environment environment) {
        String secret = properties.secret();
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("JWT_SECRET (app.jwt.secret) must be set");
        }
        if (DEV_SECRET.equals(secret) && environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("JWT_SECRET is the public development default; "
                    + "set a unique secret (openssl rand -base64 48) before running with the prod profile");
        }
        byte[] material;
        try {
            material = Decoders.BASE64.decode(secret);
        } catch (RuntimeException e) {
            throw new IllegalStateException("JWT_SECRET must be base64 (openssl rand -base64 48)", e);
        }
        if (material.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("JWT_SECRET must decode to at least " + MIN_SECRET_BYTES + " bytes");
        }
        this.platformAccessKey = Keys.hmacShaKeyFor(material);
        this.actionTokenKey = Keys.hmacShaKeyFor(derive(material, ACTION_LABEL));
        this.loginChallengeKey = Keys.hmacShaKeyFor(derive(material, CHALLENGE_LABEL));
        this.systemOwnerKey = Keys.hmacShaKeyFor(derive(material, SYSTEM_OWNER_LABEL));
        this.secretMaterial = material.clone();
    }

    /** A 32-byte key derived from the JWT secret for another purpose, named
     * by {@code label}. Used where no dedicated key is configured. */
    public byte[] derivedKey(String label) {
        return derive(secretMaterial, label);
    }

    /** Key of platform (console) access tokens. */
    public SecretKey platformAccessKey() {
        return platformAccessKey;
    }

    /** Key of organisation action tokens (pending-step tokens). */
    public SecretKey actionTokenKey() {
        return actionTokenKey;
    }

    /** Key of organisation login-challenge tokens (2FA / verify at login). */
    public SecretKey loginChallengeKey() {
        return loginChallengeKey;
    }

    /** Key of system owner access tokens (never valid as a platform or org token). */
    public SecretKey systemOwnerKey() {
        return systemOwnerKey;
    }

    private static byte[] derive(byte[] material, String label) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(material, "HmacSHA256"));
            return mac.doFinal(label.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }
}

package com.nexxserve.nexxauth.security.system;

import com.nexxserve.nexxauth.entity.SystemOwner;
import com.nexxserve.nexxauth.security.jwt.JwtProperties;
import com.nexxserve.nexxauth.security.jwt.TokenKeys;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import java.time.Instant;
import java.util.Date;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Service;

/**
 * System owner access tokens: HS256 under a key of their own (so a platform or
 * organisation token can never pass as one, nor the reverse), a {@code system}
 * type and audience, and a short lifetime with no refresh token.
 */
@Service
public class SystemJwtService {

    static final String TYPE = "system";
    static final String AUDIENCE = "nexxauth-system";
    /** The owner's password version (its change time in ms): a new password ends every older token. */
    static final String PASSWORD_VERSION = "pv";

    private final JwtProperties jwtProperties;
    private final SystemOwnerProperties properties;
    private final SecretKey key;

    public SystemJwtService(JwtProperties jwtProperties, SystemOwnerProperties properties, TokenKeys tokenKeys) {
        this.jwtProperties = jwtProperties;
        this.properties = properties;
        this.key = tokenKeys.systemOwnerKey();
    }

    public String issue(SystemOwner owner) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(String.valueOf(owner.getId()))
                .issuer(jwtProperties.issuer())
                .audience().add(AUDIENCE).and()
                .claim("type", TYPE)
                .claim(PASSWORD_VERSION, passwordVersion(owner))
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(properties.sessionTtl())))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    /** The value the {@code pv} claim must carry for {@code owner}'s current password. */
    static long passwordVersion(SystemOwner owner) {
        return owner.getPasswordChangedAt() == null ? 0L : owner.getPasswordChangedAt().toEpochMilli();
    }

    /** Lifetime of an issued token, in seconds. */
    public long ttlSeconds() {
        return properties.sessionTtl().toSeconds();
    }

    /** Verifies the token; throws {@link JwtException} when it is not a valid owner token. */
    public Claims parse(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .requireIssuer(jwtProperties.issuer())
                .requireAudience(AUDIENCE)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        if (!TYPE.equals(claims.get("type", String.class))) {
            throw new JwtException("Not a system owner token");
        }
        return claims;
    }
}

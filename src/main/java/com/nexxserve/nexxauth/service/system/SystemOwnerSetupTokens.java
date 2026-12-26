package com.nexxserve.nexxauth.service.system;

import com.nexxserve.nexxauth.entity.SystemOwner;
import com.nexxserve.nexxauth.security.system.SystemOwnerProperties;
import com.nexxserve.nexxauth.util.Hashes;
import com.nexxserve.nexxauth.util.RefreshTokens;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** One-time setup tokens: 256 random bits, of which only the SHA-256 is stored. */
@Component
public class SystemOwnerSetupTokens {

    private final SystemOwnerProperties properties;

    public SystemOwnerSetupTokens(SystemOwnerProperties properties) {
        this.properties = properties;
    }

    /** Gives {@code owner} a fresh setup token (replacing any earlier one) and returns it. */
    public String issue(SystemOwner owner, Instant now) {
        String raw = RefreshTokens.generateRaw();
        owner.setSetupTokenHash(hash(raw));
        owner.setSetupTokenExpiresAt(now.plus(properties.setupTokenTtl()));
        return raw;
    }

    public static String hash(String raw) {
        return Hashes.sha256Hex(raw);
    }
}

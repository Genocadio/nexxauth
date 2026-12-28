package com.nexxserve.nexxauth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/**
 * A console account's authenticator app (TOTP): its sealed secret, whether
 * setup is finished, the last time step used, its recovery codes, and the
 * ticket of a sign-in waiting for a code.
 */
@Getter
@Setter
@Entity
@Table(name = "platform_user_authenticators")
public class PlatformUserAuthenticator extends BaseEntity {

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "platform_user_id", nullable = false, unique = true)
    private PlatformUser platformUser;

    /** Base32, sealed with the signing-key cipher. */
    @Column(name = "secret", nullable = false, length = 255)
    private String secret;

    /** Null while being set up: it is used for sign-in once a code confirms it. */
    @Column(name = "enabled_at")
    private Instant enabledAt;

    /** The time step of the last accepted code: that code, or an older one, cannot be used again. */
    @Column(name = "last_step")
    private Long lastStep;

    /** SHA-256 hashes, comma-separated; a used one is removed. */
    @Column(name = "recovery_code_hashes", length = 1000)
    private String recoveryCodeHashes;

    @Column(name = "ticket_hash", length = 100, unique = true)
    private String ticketHash;

    @Column(name = "ticket_expires_at")
    private Instant ticketExpiresAt;

    @Column(name = "ticket_attempts", nullable = false)
    private int ticketAttempts;

    public boolean isEnabled() {
        return enabledAt != null;
    }
}

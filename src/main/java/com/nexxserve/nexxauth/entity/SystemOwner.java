package com.nexxserve.nexxauth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * The owner of the whole installation, above every platform. Never registers:
 * created at startup with no password and a one-time setup token, which the
 * owner exchanges for a password of their own.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "system_owners")
public class SystemOwner extends BaseEntity {

    @Column(name = "email", nullable = false, unique = true)
    private String email;

    @Column(name = "password_hash")
    private String passwordHash;

    @Column(name = "enabled", nullable = false)
    private boolean enabled = true;

    /** Tokens issued before this instant are refused (a password change ends every session). */
    @Column(name = "password_changed_at")
    private Instant passwordChangedAt;

    /** SHA-256 (hex) of the pending setup token; null once a password is set. */
    @Column(name = "setup_token_hash", length = 64)
    private String setupTokenHash;

    @Column(name = "setup_token_expires_at")
    private Instant setupTokenExpiresAt;

    public SystemOwner(String email) {
        this.email = email;
    }

    public boolean hasPassword() {
        return passwordHash != null;
    }
}

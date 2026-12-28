package com.nexxserve.nexxauth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * A console account. Authenticates with email + password and belongs to any
 * number of platforms through {@link PlatformMembership}s, one role each.
 */
@Getter
@Setter
@Entity
@Table(name = "platform_users")
public class PlatformUser extends BaseEntity {

    @Column(name = "first_name", nullable = false, length = 100)
    private String firstName;

    @Column(name = "last_name", nullable = false, length = 100)
    private String lastName;

    @Column(name = "email", nullable = false, unique = true, length = 255)
    private String email;

    @Column(name = "password", nullable = false, length = 100)
    private String password;

    @Column(name = "phone", length = 30)
    private String phone;

    @Column(name = "enabled", nullable = false)
    private boolean enabled = true;

    /** When the account proved its email with a code; null until then. */
    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    /** Every sign-in also needs a code emailed to the account. */
    @Column(name = "two_factor_enabled", nullable = false)
    private boolean twoFactorEnabled = false;

    /** When the account first created or joined a platform; {@code null}
     * until then (such accounts are removed an hour after sign-up). */
    @Column(name = "first_joined_at")
    private Instant firstJoinedAt;
}

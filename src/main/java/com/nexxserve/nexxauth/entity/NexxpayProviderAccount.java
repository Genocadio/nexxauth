package com.nexxserve.nexxauth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * NexxPay's own account for one payment method, set by the system owner:
 * whether the method is offered to platforms at all, and the operator's
 * provider keys that {@code MANAGED} payments run through. The keys are
 * stored encrypted and never returned.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "nexxpay_provider_accounts")
public class NexxpayProviderAccount extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, length = 20, unique = true)
    private PaymentMethod method;

    @Column(name = "offered", nullable = false)
    private boolean offered;

    /** AES-GCM sealed JSON of the operator's provider keys. */
    @Column(name = "credentials_ciphertext", columnDefinition = "TEXT")
    private String credentialsCiphertext;

    @Column(name = "credentials_updated_at")
    private Instant credentialsUpdatedAt;

    /** What the provider charges NexxPay, in basis points (250 = 2.5 %). */
    @Column(name = "provider_rate_bps", nullable = false)
    private int providerRateBps;

    /** What a platform pays unless the owner gives it its own rate, in basis points. */
    @Column(name = "default_rate_bps", nullable = false)
    private int defaultRateBps;

    @Column(name = "updated_by")
    private String updatedBy;

    public NexxpayProviderAccount(PaymentMethod method) {
        this.method = method;
    }

    public boolean hasCredentials() {
        return credentialsCiphertext != null;
    }
}

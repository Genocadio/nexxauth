package com.nexxserve.nexxauth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * A tenant's setup for one payment method: on or off, and whether payments run
 * through NexxPay's provider account or the tenant's own. The tenant's own
 * provider credentials are stored encrypted and are never returned.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "organisation_payment_methods")
public class OrganisationPaymentMethod extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organisation_id", nullable = false)
    private Organisation organisation;

    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, length = 20)
    private PaymentMethod method;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Enumerated(EnumType.STRING)
    @Column(name = "mode", nullable = false, length = 10)
    private PaymentMode mode = PaymentMode.MANAGED;

    /** AES-GCM sealed JSON of the tenant's provider credentials (BYOK only). */
    @Column(name = "credentials_ciphertext", columnDefinition = "TEXT")
    private String credentialsCiphertext;

    @Column(name = "credentials_updated_at")
    private Instant credentialsUpdatedAt;

    public OrganisationPaymentMethod(Organisation organisation, PaymentMethod method) {
        this.organisation = organisation;
        this.method = method;
    }

    public boolean hasCredentials() {
        return credentialsCiphertext != null;
    }
}

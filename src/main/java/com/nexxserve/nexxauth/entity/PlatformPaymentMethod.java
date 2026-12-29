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

/**
 * A platform's choice for one payment method: whether its tenants may use it,
 * and whether they may bring their own provider keys for it. A method the
 * operator has not made available can never be enabled here.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "platform_payment_methods")
public class PlatformPaymentMethod extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "platform_id", nullable = false)
    private Platform platform;

    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, length = 20)
    private PaymentMethod method;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Column(name = "allow_byok", nullable = false)
    private boolean allowByok;

    public PlatformPaymentMethod(Platform platform, PaymentMethod method) {
        this.platform = platform;
        this.method = method;
    }

    /** This platform's rate in basis points, set only by the system owner; null: the method's default. */
    @Column(name = "rate_bps")
    private Integer rateBps;
}

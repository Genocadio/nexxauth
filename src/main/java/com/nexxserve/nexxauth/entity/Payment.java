package com.nexxserve.nexxauth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * One payment requested by a tenant. Amounts are in the currency's minor unit
 * (RWF has none, so 1500 means RWF 1,500). The idempotency key, when the
 * caller sends one, is unique per organisation. Its status only moves from
 * pending to one final status; {@link #version} makes two concurrent answers
 * (a callback and a status check) unable to both apply.
 */
@Getter
@Setter
@Entity
@Table(name = "payments")
public class Payment extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organisation_id", nullable = false)
    private Organisation organisation;

    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, length = 20)
    private PaymentMethod method;

    @Enumerated(EnumType.STRING)
    @Column(name = "mode", nullable = false, length = 10)
    private PaymentMode mode;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PaymentStatus status = PaymentStatus.PENDING;

    /** The payer's handle at the provider: a phone number for mobile money. */
    @Column(name = "payer", length = 255)
    private String payer;

    /** The tenant's own reference, e.g. an order number. */
    @Column(name = "reference", length = 100)
    private String reference;

    @Column(name = "description", length = 255)
    private String description;

    @Column(name = "idempotency_key", length = 100)
    private String idempotencyKey;

    @Column(name = "provider_reference", length = 100)
    private String providerReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "failure_code", length = 40)
    private PaymentFailureCode failureCode;

    /** NexxPay's message for {@link #failureCode}; never the provider's own text. */
    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    /** When it reached its final status. */
    @Column(name = "completed_at")
    private Instant completedAt;

    /** When to next ask the provider about a pending payment; null when final. */
    @Column(name = "next_check_at")
    private Instant nextCheckAt;

    @Column(name = "check_attempts", nullable = false)
    private int checkAttempts;

    /**
     * The provider reported success after the payment had already ended:
     * money may have been collected, so it must be refunded or reconciled.
     */
    @Column(name = "needs_review", nullable = false)
    private boolean needsReview;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "sandbox", nullable = false)
    private boolean sandbox;

    /** Who asked for it: a client name or a console account's email. */
    @Column(name = "requested_by", length = 255)
    private String requestedBy;

    /** The provider that ran it ("mtn-momo", or "sandbox"); null on payments made before it was recorded. */
    @Column(name = "provider", length = 40)
    private String provider;

    /*
     * What it was charged, fixed at creation. Null for BYOK (the money lands in
     * the tenant's own account) and on payments made before rates existed.
     */
    @Column(name = "fee_rate_bps")
    private Integer feeRateBps;

    @Column(name = "provider_rate_bps")
    private Integer providerRateBps;

    /** NexxPay's fee to the platform. */
    @Column(name = "fee_minor")
    private Long feeMinor;

    /** What the provider charges NexxPay. */
    @Column(name = "provider_fee_minor")
    private Long providerFeeMinor;

    /** What NexxPay owes the organisation once it succeeds: amount less the fee. */
    @Column(name = "net_minor")
    private Long netMinor;
}

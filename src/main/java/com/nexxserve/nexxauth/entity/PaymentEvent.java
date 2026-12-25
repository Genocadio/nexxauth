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

/** One step in a payment's history: the status it reached, and why. Never changed once written. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "payment_events")
public class PaymentEvent extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false)
    private Payment payment;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PaymentStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "failure_code", length = 40)
    private PaymentFailureCode failureCode;

    @Column(name = "message", length = 255)
    private String message;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 20)
    private PaymentEventSource source;

    /** The status the payment now has. */
    public PaymentEvent(Payment payment, PaymentEventSource source, String message) {
        this(payment, payment.getStatus(), payment.getFailureCode(), source, message);
    }

    /** A status reported for the payment, which may differ from its own (a late answer). */
    public PaymentEvent(Payment payment, PaymentStatus status, PaymentFailureCode failureCode,
                        PaymentEventSource source, String message) {
        this.payment = payment;
        this.status = status;
        this.failureCode = failureCode;
        this.source = source;
        this.message = message;
    }
}

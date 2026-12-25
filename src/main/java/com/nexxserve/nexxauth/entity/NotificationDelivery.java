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
 * One code or link sent to an address on an organisation's behalf, and how
 * far it got. The code itself is never stored here.
 */
@Getter
@Setter
@Entity
@Table(name = "notification_deliveries")
public class NotificationDelivery extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organisation_id", nullable = false)
    private Organisation organisation;

    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false, length = 40)
    private VerificationPurpose purpose;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 10)
    private VerificationChannel channel;

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery", nullable = false, length = 10)
    private VerificationDelivery delivery;

    /** The normalized email address or phone number. */
    @Column(name = "recipient", nullable = false, length = 255)
    private String recipient;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private NotificationStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "failure_code", length = 40)
    private NotificationFailureCode failureCode;

    /** The notification service's id for the send; internal, matches later status reports. */
    @Column(name = "send_id", length = 100)
    private String sendId;

    /** When it became DELIVERED or FAILED. */
    @Column(name = "completed_at")
    private Instant completedAt;

    /** When to ask nexxnotify for a delivery report next; null once it is final or no longer tracked. */
    @Column(name = "next_check_at")
    private Instant nextCheckAt;

    @Column(name = "check_attempts", nullable = false)
    private int checkAttempts;

    /** Optimistic lock: a pushed report and a poll can arrive at once. */
    @Version
    @Column(name = "version", nullable = false)
    private long version;
}

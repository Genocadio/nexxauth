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
 * One webhook to a tenant: stored with the change it reports, then sent and
 * retried by the dispatcher. {@code payload} is the exact body sent; its
 * {@code eventId} lets receivers drop a repeat.
 */
@Getter
@Setter
@Entity
@Table(name = "webhook_deliveries")
public class WebhookDelivery extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organisation_id", nullable = false)
    private Organisation organisation;

    @Column(name = "event_id", nullable = false, length = 36)
    private String eventId;

    @Column(name = "event", nullable = false, length = 60)
    private String event;

    /** The token's subject: a user id or a payment id. */
    @Column(name = "subject", nullable = false, length = 100)
    private String subject;

    @Column(name = "reason", length = 100)
    private String reason;

    @Column(name = "payload", nullable = false, columnDefinition = "TEXT")
    private String payload;

    /** Whether the deployment-wide receiver may get it when the tenant has none. */
    @Column(name = "shared_receiver_allowed", nullable = false)
    private boolean sharedReceiverAllowed;

    /** The endpoint it goes to; null once that endpoint is removed, and for the shared receiver. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "endpoint_id")
    private WebhookEndpoint endpoint;

    /** It goes to the deployment-wide receiver: the organisation had no endpoint for it. */
    @Column(name = "to_shared_receiver", nullable = false)
    private boolean toSharedReceiver;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private WebhookStatus status = WebhookStatus.PENDING;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    /** Why the last attempt failed, in our words (never the receiver's body). */
    @Column(name = "last_error", length = 255)
    private String lastError;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    /** Optimistic lock: a stale writer fails instead of overwriting a newer state. */
    @Version
    @Column(name = "version", nullable = false)
    private long version;
}

package com.nexxserve.nexxauth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;

/**
 * One of an organisation's webhook receivers (at most
 * {@value #MAX_PER_ORGANISATION}), and the event groups it gets. A group goes
 * to at most {@value #MAX_PER_GROUP} endpoints.
 */
@Getter
@Setter
@Entity
@Table(name = "webhook_endpoints")
public class WebhookEndpoint extends BaseEntity {

    public static final int MAX_PER_ORGANISATION = 5;
    public static final int MAX_PER_GROUP = 2;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organisation_id", nullable = false)
    private Organisation organisation;

    @Column(name = "name", nullable = false, length = 60)
    private String name;

    @Column(name = "url", nullable = false, length = 500)
    private String url;

    @Convert(converter = WebhookEventGroupsConverter.class)
    @Column(name = "event_groups", nullable = false, length = 100)
    private Set<WebhookEventGroup> groups = EnumSet.noneOf(WebhookEventGroup.class);

    @Column(name = "enabled", nullable = false)
    private boolean enabled = true;

    /** Since when every attempt has failed; null once one gets through. */
    @Column(name = "failing_since")
    private Instant failingSince;

    /** Why it was turned off automatically; cleared when it is turned back on. */
    @Column(name = "disabled_reason", length = 200)
    private String disabledReason;
}

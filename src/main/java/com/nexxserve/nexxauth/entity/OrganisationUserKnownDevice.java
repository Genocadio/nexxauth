package com.nexxserve.nexxauth.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@Entity
@Table(name = "organisation_user_known_devices")
public class OrganisationUserKnownDevice {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organisation_user_id", nullable = false)
    private OrganisationUser user;

    @Column(name = "device_fingerprint", nullable = false, length = 128)
    private String deviceFingerprint;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @Column(name = "user_agent", length = 2000)
    private String userAgent;

    @Column(name = "hostname", length = 255)
    private String hostname;

    @Column(name = "country_code", length = 10)
    private String countryCode;

    @Column(name = "first_seen_at", nullable = false)
    private Instant firstSeenAt = Instant.now();

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt = Instant.now();

    @Column(name = "seen_count", nullable = false)
    private int seenCount = 1;
}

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
 * One NexxNotify channel for a platform: {@code allowed} is the system owner's
 * decision, {@code enabled} the platform's own switch. It sends only when both
 * are true.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "platform_notify_channels")
public class PlatformNotifyChannel extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "platform_id", nullable = false)
    private Platform platform;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 16)
    private NotifyChannel channel;

    @Column(name = "allowed", nullable = false)
    private boolean allowed = true;

    @Column(name = "enabled", nullable = false)
    private boolean enabled = true;

    public PlatformNotifyChannel(Platform platform, NotifyChannel channel) {
        this.platform = platform;
        this.channel = channel;
    }

    public boolean usable() {
        return allowed && enabled;
    }
}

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

/** The system owner's switch for one optional service of a platform. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "platform_service_settings")
public class PlatformServiceSetting extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "platform_id", nullable = false)
    private Platform platform;

    @Enumerated(EnumType.STRING)
    @Column(name = "service", nullable = false, length = 20)
    private PlatformService service;

    @Column(name = "enabled", nullable = false)
    private boolean enabled = true;

    public PlatformServiceSetting(Platform platform, PlatformService service) {
        this.platform = platform;
        this.service = service;
    }
}

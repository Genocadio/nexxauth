package com.nexxserve.nexxauth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** A recommended step an organisation user hid until {@code dismissedUntil}. */
@Getter
@Setter
@Entity
@Table(name = "organisation_user_step_dismissals")
public class OrgUserStepDismissal extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organisation_user_id", nullable = false)
    private OrganisationUser organisationUser;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 30)
    private OrgUserAction action;

    @Column(name = "dismissed_until", nullable = false)
    private Instant dismissedUntil;
}

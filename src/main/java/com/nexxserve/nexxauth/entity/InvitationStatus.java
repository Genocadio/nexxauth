package com.nexxserve.nexxauth.entity;

/** Lifecycle of a {@link PlatformInvitation}; only {@link #PENDING} ones can be answered. */
public enum InvitationStatus {
    PENDING,
    ACCEPTED,
    DECLINED,
    REVOKED
}

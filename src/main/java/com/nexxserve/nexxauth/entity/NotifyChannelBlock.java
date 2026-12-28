package com.nexxserve.nexxauth.entity;

/** Why a NexxNotify channel cannot send, from the outermost reason in. */
public enum NotifyChannelBlock {
    /** No NexxNotify URL is set for this installation. */
    NEXXNOTIFY_NOT_CONFIGURED,
    /** The system owner switched NexxNotify off for the platform. */
    NEXXNOTIFY_OFF_FOR_PLATFORM,
    /** The system owner has not allowed the channel for the platform. */
    NOT_ALLOWED,
    /** The platform switched the channel off. */
    OFF_FOR_PLATFORM,
    /** NexxNotify did not answer. */
    NEXXNOTIFY_UNREACHABLE,
    /** NexxNotify has the channel off or no provider for it. */
    NOT_SET_UP
}

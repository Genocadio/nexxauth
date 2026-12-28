package com.nexxserve.nexxauth.entity;

/**
 * Whether a code a client asked for must be entered from the IP that asked
 * for it. {@link #DEFAULT} follows the server's {@code app.verification.ip-binding}.
 */
public enum CodeIpBinding {
    /** The server's setting. */
    DEFAULT,
    /** The same address. */
    EXACT,
    /** The same IPv4 /24 or IPv6 /64: for mobile and dual-stack users whose address shifts. */
    NETWORK,
    /** No IP check (the code still goes with its token). */
    OFF
}

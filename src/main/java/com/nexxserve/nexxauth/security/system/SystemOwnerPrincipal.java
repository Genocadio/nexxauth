package com.nexxserve.nexxauth.security.system;

/** The authenticated system owner of a {@code /system/**} request. */
public record SystemOwnerPrincipal(Long id, String email) {

    /** Name recorded as the actor in audit logs. */
    public String auditName() {
        return "system-owner:" + email;
    }
}

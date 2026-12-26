package com.nexxserve.nexxauth.dto.response;

import java.time.Instant;

/** One platform in the system owner's list, with its size and service switches. */
public record SystemPlatformSummary(String slug, String name, Instant createdAt, long organisations,
                                    long members, long organisationUsers, long clients,
                                    boolean nexxnotifyEnabled, boolean nexxpayEnabled) {
}

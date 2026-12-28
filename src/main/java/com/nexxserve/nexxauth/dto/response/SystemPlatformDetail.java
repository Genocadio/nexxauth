package com.nexxserve.nexxauth.dto.response;

import java.util.List;

/** Everything the system owner manages for one platform. */
public record SystemPlatformDetail(SystemPlatformSummary summary, PlatformServicesResponse services,
                                   List<SystemPlatformMember> members,
                                   List<SystemOrganisationSummary> organisations,
                                   /** Its super users must sign in in two steps. */
                                   boolean superUserTwoStepRequired) {
}

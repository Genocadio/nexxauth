package com.nexxserve.nexxauth.dto.response;

import java.util.List;

/** An organisation of a platform, with its user count and clients. */
public record SystemOrganisationSummary(Long id, String slug, String name, long users,
                                        List<SystemClientSummary> clients) {
}

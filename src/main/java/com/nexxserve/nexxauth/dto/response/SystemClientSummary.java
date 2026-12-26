package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.ClientType;

/** An organisation's client (app) as the system owner sees it. */
public record SystemClientSummary(Long id, String name, ClientType type, boolean enabled) {
}

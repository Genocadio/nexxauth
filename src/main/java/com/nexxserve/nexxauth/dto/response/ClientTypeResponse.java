package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.ClientService;
import com.nexxserve.nexxauth.entity.ClientType;

import java.util.Set;

/**
 * What a client type is for and what it may do. {@code authentication} is
 * {@code ALWAYS} (a token is issued), {@code NEVER} or {@code OPTIONAL}.
 */
public record ClientTypeResponse(ClientType type, String authentication, Set<ClientService> allowedServices,
                                 Set<ClientService> defaultServices, String description) {
}

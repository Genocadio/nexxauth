package com.nexxserve.nexxauth.security.client;

import com.nexxserve.nexxauth.service.organisation.OrganisationAccess;
import com.nexxserve.nexxauth.security.OrgActor;
import com.nexxserve.nexxauth.entity.ClientType;
import com.nexxserve.nexxauth.entity.Permission;
import com.nexxserve.nexxauth.entity.Role;

import java.util.EnumSet;
import java.util.Set;

/**
 * Principal attached to the {@code SecurityContext} when a request is
 * authenticated by a client's static token (see {@link ClientTokenFilter}).
 * An authenticated client acts like an org user scoped to its own organisation
 * (enforced by {@link OrganisationAccess}) that
 * may manage users and read the user-field schema: what a backend integration
 * needs. It may not change the user-field schema, and, having no platform role,
 * never passes a platform super-user check (clients, signing keys, roles,
 * organisation settings), so a leaked static token cannot reconfigure the
 * organisation.
 */
public record ClientPrincipal(Long id, String name, ClientType type, Long organisationId) implements OrgActor {

    private static final Set<Permission> CLIENT_PERMISSIONS = Set.copyOf(EnumSet.of(
            Permission.ORGANISATION_USER_READ,
            Permission.ORGANISATION_USER_CREATE,
            Permission.ORGANISATION_USER_UPDATE,
            Permission.ORGANISATION_USER_DELETE,
            Permission.ORGANISATION_USER_FIELD_READ));

    @Override
    public Long platformId() {
        return null;
    }

    @Override
    public Role platformRole() {
        return null;
    }

    @Override
    public Long organisationId() {
        return organisationId;
    }

    @Override
    public Set<Permission> permissions() {
        return CLIENT_PERMISSIONS;
    }
}

package com.nexxserve.nexxauth.security.client;

import com.nexxserve.nexxauth.entity.ClientService;
import com.nexxserve.nexxauth.entity.ClientType;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.Permission;
import com.nexxserve.nexxauth.entity.Role;
import com.nexxserve.nexxauth.security.OrgActor;
import com.nexxserve.nexxauth.service.organisation.OrganisationAccess;

import java.util.EnumSet;
import java.util.Set;

/**
 * Principal attached to the {@code SecurityContext} when a request is
 * authenticated by a client's static token (see {@link ClientTokenFilter}).
 * It is scoped to the client's own organisation (enforced by
 * {@link OrganisationAccess}) and may only use the {@link ClientService}s the
 * client was given, never more than its type allows: with {@code USERS} it may
 * manage users and read the user-field schema, but never change the schema.
 * Having no platform role, it never passes a platform super-user check
 * (clients, signing keys, roles, organisation settings), so a leaked token
 * cannot reconfigure the organisation.
 */
public record ClientPrincipal(Long id, String name, ClientType type, Long organisationId,
                              Set<ClientService> services) implements OrgActor {

    private static final Set<Permission> USER_PERMISSIONS = Set.copyOf(EnumSet.of(
            Permission.ORGANISATION_USER_READ,
            Permission.ORGANISATION_USER_CREATE,
            Permission.ORGANISATION_USER_UPDATE,
            Permission.ORGANISATION_USER_DELETE,
            Permission.ORGANISATION_USER_FIELD_READ));

    /** Keeps only the services the client's type may hold, whatever is stored. */
    public ClientPrincipal {
        services = Set.copyOf(ClientService.effective(type, services));
    }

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
        return services.contains(ClientService.USERS) ? USER_PERMISSIONS : Set.of();
    }

    @Override
    public String auditName() {
        return "client:" + name;
    }

    /** A client of {@code organisation} that was given {@code service}. */
    public boolean canUse(ClientService service, Organisation organisation) {
        return services.contains(service) && organisation.getId().equals(organisationId);
    }

    /** A client of {@code organisation}, whatever it may do there. */
    public boolean belongsTo(Organisation organisation) {
        return organisation.getId().equals(organisationId);
    }
}

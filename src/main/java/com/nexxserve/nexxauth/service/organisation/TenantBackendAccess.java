package com.nexxserve.nexxauth.service.organisation;

import com.nexxserve.nexxauth.entity.ClientService;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.exception.ForbiddenException;
import com.nexxserve.nexxauth.security.OrgActor;
import com.nexxserve.nexxauth.security.client.ClientPrincipal;
import com.nexxserve.nexxauth.service.platform.PlatformAccess;
import org.springframework.stereotype.Component;

/**
 * Access to a tenant's operational records (payments, sent notifications,
 * webhook deliveries): its own backend, a SERVER client given that
 * {@link ClientService}, or the console. Reading needs platform membership,
 * changing needs a super user. Other clients and the tenant's end users never
 * get in.
 */
@Component
public class TenantBackendAccess {

    private final PlatformAccess platformAccess;
    private final OrganisationAccess organisationAccess;

    public TenantBackendAccess(PlatformAccess platformAccess, OrganisationAccess organisationAccess) {
        this.platformAccess = platformAccess;
        this.organisationAccess = organisationAccess;
    }

    /** The organisation on the platform, if {@code actor} may read its {@code service} records. */
    public Organisation readable(String platformSlug, Long organisationId, ClientService service, OrgActor actor) {
        Platform platform = platformAccess.findPlatform(platformSlug);
        Organisation organisation = organisationAccess.findOrganisationById(platform, organisationId);
        requireRead(platform, organisation, service, actor);
        return organisation;
    }

    /** The organisation on the platform, if {@code actor} may act on its {@code service} records. */
    public Organisation writable(String platformSlug, Long organisationId, ClientService service, OrgActor actor) {
        Platform platform = platformAccess.findPlatform(platformSlug);
        Organisation organisation = organisationAccess.findOrganisationById(platform, organisationId);
        requireWrite(platform, organisation, service, actor);
        return organisation;
    }

    /**
     * The organisation, if {@code actor} is a super user of its platform in the
     * console: for settings an API client must not change, such as where
     * webhooks go.
     */
    public Organisation consoleOnly(String platformSlug, Long organisationId, OrgActor actor, String what) {
        Platform platform = platformAccess.findPlatform(platformSlug);
        Organisation organisation = organisationAccess.findOrganisationById(platform, organisationId);
        if (actor == null || !actor.isPlatformUser()) {
            throw new ForbiddenException(what + " can only be changed in the console, by a platform super user");
        }
        platformAccess.requireSuperUser(platform, actor);
        return organisation;
    }

    public void requireRead(Platform platform, Organisation organisation, ClientService service, OrgActor actor) {
        if (!clientMayUse(organisation, service, actor)) {
            platformAccess.requireMember(platform, console(actor, organisation, service));
        }
    }

    public void requireWrite(Platform platform, Organisation organisation, ClientService service, OrgActor actor) {
        if (!clientMayUse(organisation, service, actor)) {
            platformAccess.requireSuperUser(platform, console(actor, organisation, service));
        }
    }

    private static boolean clientMayUse(Organisation organisation, ClientService service, OrgActor actor) {
        return actor instanceof ClientPrincipal client && client.canUse(service, organisation);
    }

    /** The console user acting, or why a client of this organisation is refused. */
    private static OrgActor console(OrgActor actor, Organisation organisation, ClientService service) {
        if (actor instanceof ClientPrincipal client && client.belongsTo(organisation)) {
            throw new ForbiddenException("This client may not use " + service
                    + "; a SERVER client must be given it in the client's services");
        }
        if (actor == null || !actor.isPlatformUser()) {
            throw new ForbiddenException("Only the organisation's backend or the console can do this");
        }
        return actor;
    }
}

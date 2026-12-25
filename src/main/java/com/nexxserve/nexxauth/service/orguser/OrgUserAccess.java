package com.nexxserve.nexxauth.service.orguser;

import com.nexxserve.nexxauth.service.organisation.OrganisationAccess;
import com.nexxserve.nexxauth.service.platform.PlatformAccess;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.Permission;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.exception.ForbiddenException;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.security.OrgActor;
import com.nexxserve.nexxauth.security.OrgUserPrincipal;
import org.springframework.stereotype.Component;

/**
 * Access checks and lookups of the organisation-user management endpoints:
 * the organisation of the URL (with the caller's read or write right) and the
 * user being managed.
 */
@Component
public class OrgUserAccess {

    private final PlatformAccess platformAccess;
    private final OrganisationAccess organisationAccess;
    private final OrganisationUserRepository userRepository;

    public OrgUserAccess(PlatformAccess platformAccess, OrganisationAccess organisationAccess,
                         OrganisationUserRepository userRepository) {
        this.platformAccess = platformAccess;
        this.organisationAccess = organisationAccess;
        this.userRepository = userRepository;
    }

    /** The organisation, readable by the caller. */
    public Organisation forRead(String platformSlug, Long organisationId, OrgActor requester) {
        Platform platform = platformAccess.findPlatform(platformSlug);
        Organisation organisation = organisationAccess.findOrganisationById(platform, organisationId);
        organisationAccess.requireRead(platform, organisation, requester);
        return organisation;
    }

    /** The organisation, when the caller holds {@code permission} in it. */
    public Organisation forWrite(String platformSlug, Long organisationId, OrgActor requester,
                                 Permission permission) {
        Platform platform = platformAccess.findPlatform(platformSlug);
        Organisation organisation = organisationAccess.findOrganisationById(platform, organisationId);
        organisationAccess.requireWrite(platform, organisation, requester, permission);
        return organisation;
    }

    /** A user of the organisation that is not deleted, else 404. */
    public OrganisationUser user(Organisation organisation, Long userId) {
        return userRepository.findByIdAndOrganisationId(userId, organisation.getId())
                .filter(u -> !u.isDeleted())
                .orElseThrow(() -> ResourceNotFoundException.of("Organisation user", userId));
    }

    /** A user of the organisation including deleted ones, else 404. */
    public OrganisationUser anyUser(Organisation organisation, Long userId) {
        return userRepository.findByIdAndOrganisationId(userId, organisation.getId())
                .orElseThrow(() -> ResourceNotFoundException.of("Organisation user", userId));
    }

    /** The organisation of a request about user {@code userId}: the user may
     * act on their own account; anyone else needs the update permission. */
    public Organisation forUser(String platformSlug, Long organisationId, Long userId, OrgActor requester) {
        if (!requester.isPlatformUser() && requester instanceof OrgUserPrincipal principal
                && principal.id().equals(userId)) {
            Platform platform = platformAccess.findPlatform(platformSlug);
            Organisation organisation = organisationAccess.findOrganisationById(platform, organisationId);
            organisationAccess.requireOrgUserOf(organisation, requester);
            return organisation;
        }
        return forWrite(platformSlug, organisationId, requester, Permission.ORGANISATION_USER_UPDATE);
    }

    /** The caller's own account. Platform users have no organisation profile. */
    public OrganisationUser own(String platformSlug, Long organisationId, OrgActor requester) {
        if (requester.isPlatformUser()) {
            throw new ForbiddenException("Platform users have no organisation profile");
        }
        Platform platform = platformAccess.findPlatform(platformSlug);
        Organisation organisation = organisationAccess.findOrganisationById(platform, organisationId);
        organisationAccess.requireOrgUserOf(organisation, requester);
        return user(organisation, ((OrgUserPrincipal) requester).id());
    }
}

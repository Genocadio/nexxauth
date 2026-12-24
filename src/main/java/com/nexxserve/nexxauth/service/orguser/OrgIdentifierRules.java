package com.nexxserve.nexxauth.service.orguser;

import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.exception.ConflictException;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** Uniqueness of email, username and phone within an organisation. */
@Component
public class OrgIdentifierRules {

    private final OrganisationUserRepository userRepository;

    public OrgIdentifierRules(OrganisationUserRepository userRepository) {
        this.userRepository = userRepository;
    }

    /** Throws 409 when another user of the organisation already holds one of
     * the given identifiers. {@code self} (may be null) is the user being
     * updated, whose own identifiers do not count. Null identifiers are skipped. */
    public void requireFree(Organisation organisation, String email, String username, String phone,
                            OrganisationUser self) {
        Long orgId = organisation.getId();
        if (email != null && takenByOther(userRepository.findByOrganisationIdAndEmail(orgId, email), self)) {
            throw new ConflictException("An organisation user with email " + email
                    + " already exists in this organisation");
        }
        if (username != null && takenByOther(userRepository.findByOrganisationIdAndUsername(orgId, username), self)) {
            throw new ConflictException("An organisation user with username " + username
                    + " already exists in this organisation");
        }
        if (phone != null && takenByOther(userRepository.findByOrganisationIdAndPhone(orgId, phone), self)) {
            throw new ConflictException("An organisation user with phone " + phone
                    + " already exists in this organisation");
        }
    }

    private static boolean takenByOther(Optional<OrganisationUser> holder, OrganisationUser self) {
        return holder.isPresent() && (self == null || !holder.get().getId().equals(self.getId()));
    }
}

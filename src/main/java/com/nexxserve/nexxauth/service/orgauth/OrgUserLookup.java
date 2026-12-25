package com.nexxserve.nexxauth.service.orgauth;

import com.nexxserve.nexxauth.service.orguser.OrganisationUserFieldService;
import com.nexxserve.nexxauth.service.verification.OrgVerificationCodes;
import com.nexxserve.nexxauth.entity.OrgIdentifierType;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.util.Emails;
import com.nexxserve.nexxauth.util.Phones;
import com.nexxserve.nexxauth.util.Usernames;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Finds the organisation user a sign-in identifier names, honouring which
 * identifiers the organisation allows to sign in with. Users are loaded with
 * their roles and addresses (needed to issue tokens).
 */
@Component
public class OrgUserLookup {

    private final OrganisationUserRepository userRepository;
    private final OrganisationUserFieldService userFieldService;

    public OrgUserLookup(OrganisationUserRepository userRepository, OrganisationUserFieldService userFieldService) {
        this.userRepository = userRepository;
        this.userFieldService = userFieldService;
    }

    /**
     * The user signing in as {@code identifier}. With a type, only that
     * identifier (usernames also match login-enabled user fields); without
     * one, each enabled identifier in turn, then the login-enabled user fields.
     */
    public Optional<OrganisationUser> bySignInIdentifier(Organisation organisation, String identifier,
                                                         OrgIdentifierType type) {
        if (type != null) {
            return switch (type) {
                case EMAIL -> organisation.isEmailCanLogin() ? byEmail(organisation, identifier) : Optional.empty();
                case PHONE -> organisation.isPhoneCanLogin() ? byPhone(organisation, identifier) : Optional.empty();
                case USERNAME -> (organisation.isUsernameCanLogin() ? byUsername(organisation, identifier)
                        : Optional.<OrganisationUser>empty())
                        .or(() -> userFieldService.findUserByLoginField(organisation, identifier));
            };
        }
        // Untyped: the identifier's shape decides what is tried first, so a
        // real email or phone always wins over a username (or one created
        // before usernames were restricted) spelled the same way.
        Optional<OrganisationUser> byShape = Usernames.looksLikeEmail(identifier) ? email(organisation, identifier)
                : Usernames.looksLikePhone(identifier) ? phone(organisation, identifier)
                : username(organisation, identifier);
        return byShape
                .or(() -> username(organisation, identifier))
                .or(() -> email(organisation, identifier))
                .or(() -> phone(organisation, identifier))
                .or(() -> userFieldService.findUserByLoginField(organisation, identifier));
    }

    private Optional<OrganisationUser> username(Organisation organisation, String identifier) {
        return organisation.isUsernameCanLogin() ? byUsername(organisation, identifier) : Optional.empty();
    }

    private Optional<OrganisationUser> email(Organisation organisation, String identifier) {
        return organisation.isEmailCanLogin() ? byEmail(organisation, identifier) : Optional.empty();
    }

    private Optional<OrganisationUser> phone(Organisation organisation, String identifier) {
        return organisation.isPhoneCanLogin() ? byPhone(organisation, identifier) : Optional.empty();
    }

    /** Like {@link #bySignInIdentifier}, falling back to login-enabled user
     * fields for an email/phone-typed identifier too. */
    public Optional<OrganisationUser> bySignInIdentifierOrField(Organisation organisation, String identifier,
                                                                OrgIdentifierType type) {
        return bySignInIdentifier(organisation, identifier, type)
                .or(() -> userFieldService.findUserByLoginField(organisation, identifier));
    }

    /** The channel a code for {@code identifier} goes through. */
    public static VerificationChannel channelOf(OrgIdentifierType type, String identifier) {
        if (type == OrgIdentifierType.PHONE) return VerificationChannel.SMS;
        if (type == OrgIdentifierType.EMAIL) return VerificationChannel.EMAIL;
        return OrgVerificationCodes.detectChannel(identifier);
    }

    /** {@code identifier} in the stored form of its channel. */
    public static String normalize(VerificationChannel channel, String identifier) {
        return switch (channel) {
            case EMAIL -> Emails.normalize(identifier);
            case SMS -> Phones.normalize(identifier);
        };
    }

    private Optional<OrganisationUser> byEmail(Organisation organisation, String identifier) {
        return userRepository.findWithRolesByOrganisationIdAndEmail(organisation.getId(), Emails.normalize(identifier));
    }

    private Optional<OrganisationUser> byPhone(Organisation organisation, String identifier) {
        return userRepository.findWithRolesByOrganisationIdAndPhone(organisation.getId(), Phones.normalize(identifier));
    }

    private Optional<OrganisationUser> byUsername(Organisation organisation, String identifier) {
        return userRepository.findWithRolesByOrganisationIdAndUsername(organisation.getId(), Usernames.normalize(identifier));
    }
}

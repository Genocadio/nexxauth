package com.nexxserve.nexxauth.service.orgauth;

import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.organisation.OrganisationAuthConfigService;
import com.nexxserve.nexxauth.service.orguser.OrgIdentifierRules;
import com.nexxserve.nexxauth.service.orguser.OrgUserInput;
import com.nexxserve.nexxauth.service.orguser.OrganisationUserFieldService;
import com.nexxserve.nexxauth.service.verification.OrganisationVerificationService;
import com.nexxserve.nexxauth.dto.request.OrgRegisterRequest;
import com.nexxserve.nexxauth.dto.response.OrgAuthResponse;
import com.nexxserve.nexxauth.entity.AuthType;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationAuthConfig;
import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.entity.OrganisationRole;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.SignInMethod;
import com.nexxserve.nexxauth.entity.UserLoginMethod;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.exception.ConflictException;
import com.nexxserve.nexxauth.repository.OrganisationRoleRepository;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.util.RequestInfo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;

/** Self-registration of organisation users ({@code POST /{slug}/auth/register}). */
@Service
public class OrgRegistrationService {

    private final OrgAuthGate gate;
    private final OrgIdentifierRules identifierRules;
    private final OrgSessionIssuer sessionIssuer;
    private final OrganisationUserRepository userRepository;
    private final OrganisationRoleRepository roleRepository;
    private final OrganisationAuthConfigService authConfigService;
    private final OrganisationUserFieldService userFieldService;
    private final OrganisationVerificationService verificationService;
    private final SignInMethods methods;
    private final AuthAuditService audit;

    public OrgRegistrationService(OrgAuthGate gate, OrgIdentifierRules identifierRules,
                                  OrgSessionIssuer sessionIssuer,
                                  OrganisationUserRepository userRepository,
                                  OrganisationRoleRepository roleRepository,
                                  OrganisationAuthConfigService authConfigService,
                                  OrganisationUserFieldService userFieldService,
                                  OrganisationVerificationService verificationService,
                                  SignInMethods methods, AuthAuditService audit) {
        this.gate = gate;
        this.identifierRules = identifierRules;
        this.sessionIssuer = sessionIssuer;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.authConfigService = authConfigService;
        this.userFieldService = userFieldService;
        this.verificationService = verificationService;
        this.methods = methods;
        this.audit = audit;
    }

    @Transactional
    public OrgAuthResponse register(String platformSlug, OrgRegisterRequest request, String clientId,
                                    RequestInfo requestInfo) {
        OrganisationClient client = gate.client(clientId);
        gate.admit(client, OrgAuthGate.Action.REGISTER, request.captchaToken(), requestInfo);
        Organisation organisation = gate.organisation(platformSlug, client, null);

        String email = OrgUserInput.email(request.email());
        String username = OrgUserInput.username(request.username());
        String phone = OrgUserInput.phone(request.phone());
        requireIdentifiers(organisation, email, username, phone);
        identifierRules.requireFree(organisation, email, username, phone, null);

        OrganisationUser user = newUser(organisation, request, email, username, phone);
        OrganisationAuthConfig config = authConfigService.configOf(organisation);
        boolean withPassword = applyCredentials(user, config, request.password(), email != null || phone != null);
        user.setRequireEmailVerificationAtNextLogin(config.isRequireEmailVerificationOnRegister() && email != null);
        user.setRequirePhoneVerificationAtNextLogin(config.isRequirePhoneVerificationOnRegister() && phone != null);

        OrganisationUser saved = userRepository.save(user);
        if (request.metadata() != null) {
            userFieldService.setMetadata(saved, request.metadata());
        }
        assignDefaultRoles(saved, organisation);
        OrganisationUser withRoles = userRepository.findById(saved.getId()).orElse(saved);
        gate.requireRoleAllowed(client, withRoles);
        methods.requireClientAllows(client, withRoles, withPassword ? SignInMethod.PASSWORD : SignInMethod.CODE);
        // When the org requires verification on registration, the code/link
        // goes out now and the session below stays gated until it is used.
        verificationService.sendOnRegisterVerification(organisation, withRoles);
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.ORG_REGISTER,
                OrgUserInput.auditName(saved), organisation.getSlug(), organisation.getId(), null);
        return sessionIssuer.signIn(saved, client, requestInfo);
    }

    private static OrganisationUser newUser(Organisation organisation, OrgRegisterRequest request,
                                            String email, String username, String phone) {
        OrganisationUser user = new OrganisationUser();
        user.setOrganisation(organisation);
        user.setFirstName(request.firstName());
        user.setLastName(OrgUserInput.name(request.lastName()));
        user.setUsername(username);
        if (email != null) user.addEmail(email, true, null);
        if (phone != null) user.addPhone(phone, true, null);
        return user;
    }

    /** Sets the password, or the passwordless method the organisation uses.
     * Returns whether the user registered with a password. */
    private boolean applyCredentials(OrganisationUser user, OrganisationAuthConfig config, String password,
                                     boolean hasAddress) {
        if (password != null && !password.isBlank()) {
            authConfigService.setPassword(user, password);
            // Nobody has proven they own the email/phone given here yet: until
            // they do, this password is not trusted to belong to the owner.
            user.setPasswordUnconfirmed(hasAddress);
            return true;
        }
        if (config.isPasswordEnabled()) {
            throw new BadRequestException("Password is required for the PASSWORD auth method");
        }
        if (config.getAuthType() == AuthType.OTP) {
            user.setAuthType(AuthType.OTP);
            // The per-user method gates every login, so it has to agree with the
            // org-level auth type or a passwordless registrant could never get in.
            user.setLoginMethod(UserLoginMethod.OTP);
        }
        return false;
    }

    private void assignDefaultRoles(OrganisationUser user, Organisation organisation) {
        List<OrganisationRole> defaults = roleRepository.findByOrganisationIdAndDefaultRoleTrue(organisation.getId());
        if (!defaults.isEmpty()) {
            user.setRoles(new HashSet<>(defaults));
        }
    }

    private static void requireIdentifiers(Organisation organisation, String email, String username, String phone) {
        if (organisation.isEmailRequired() && email == null)
            throw new ConflictException("A valid email is required for this organisation");
        if (organisation.isUsernameRequired() && username == null)
            throw new ConflictException("A username is required to register for this organisation");
        if (organisation.isPhoneRequired() && phone == null)
            throw new BadRequestException("A phone number is required for this organisation");
        boolean canSignIn = (organisation.isEmailCanLogin() && email != null)
                || (organisation.isUsernameCanLogin() && username != null)
                || (organisation.isPhoneCanLogin() && phone != null);
        if (!canSignIn)
            throw new BadRequestException("At least one login-enabled identifier (email, username or phone) is required");
    }
}

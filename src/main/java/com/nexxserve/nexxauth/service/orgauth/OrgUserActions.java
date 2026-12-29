package com.nexxserve.nexxauth.service.orgauth;

import com.nexxserve.nexxauth.dto.response.LoginChallenge;
import com.nexxserve.nexxauth.dto.response.OrgAuthStep;
import com.nexxserve.nexxauth.dto.response.OrgAuthStep.Endpoint;
import com.nexxserve.nexxauth.dto.response.OrgAuthStep.Level;
import com.nexxserve.nexxauth.dto.response.OrgAuthStep.Reason;
import com.nexxserve.nexxauth.dto.response.OrgAuthStep.Target;
import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.entity.NotifyChannelBlock;
import com.nexxserve.nexxauth.entity.OrgUserAction;
import com.nexxserve.nexxauth.entity.OrgUserStepDismissal;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationAuthConfig;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.OrganisationUserField;
import com.nexxserve.nexxauth.entity.OrganisationUserFieldValue;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationPurpose;
import com.nexxserve.nexxauth.repository.OrgUserStepDismissalRepository;
import com.nexxserve.nexxauth.repository.OrganisationUserFieldRepository;
import com.nexxserve.nexxauth.repository.OrganisationUserFieldValueRepository;
import com.nexxserve.nexxauth.service.notify.NotifyChannelAvailability;
import com.nexxserve.nexxauth.service.organisation.OrganisationAuthConfigService;
import com.nexxserve.nexxauth.util.Masking;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Works out what an organisation user still has to do, returned on every org
 * sign-in and refresh as {@link OrgAuthStep steps} (with how strongly and how)
 * and, for older clients, as the plain {@code actions} names.
 *
 * <p>A {@code REQUIRED} step gates the session: the user gets a 5-minute action
 * token, no refresh token, and only the step's endpoints until it is done.
 * Those are a temporary password, and a verification the organisation or an
 * administrator demands once its deadline (if any) has passed. Before the
 * deadline the verification is {@code REQUIRED_SOON}. A verification is only
 * ever required while its channel can send: one that is not set up drops the
 * step rather than lock the user out (a NexxNotify outage does not lift it).
 * Everything else is {@code RECOMMENDED}, and the user may hide it for a while.
 */
@Component
public class OrgUserActions {

    /** Access-token lifetime issued while a gating action is pending, fixed
     * regardless of the organisation's session settings. */
    public static final Duration GATING_ACCESS_TTL = Duration.ofMinutes(5);

    private static final Comparator<OrgAuthStep> MOST_PRESSING_FIRST =
            Comparator.comparing(OrgAuthStep::level);

    private final OrganisationUserFieldRepository fieldRepository;
    private final OrganisationUserFieldValueRepository valueRepository;
    private final OrganisationAuthConfigService authConfigService;
    private final NotifyChannelAvailability availability;
    private final OrgUserStepDismissalRepository dismissals;

    public OrgUserActions(OrganisationUserFieldRepository fieldRepository,
                          OrganisationUserFieldValueRepository valueRepository,
                          OrganisationAuthConfigService authConfigService,
                          NotifyChannelAvailability availability,
                          OrgUserStepDismissalRepository dismissals) {
        this.fieldRepository = fieldRepository;
        this.valueRepository = valueRepository;
        this.authConfigService = authConfigService;
        this.availability = availability;
        this.dismissals = dismissals;
    }

    /** The user's steps, most pressing first; dismissed suggestions are left out. */
    public List<OrgAuthStep> steps(OrganisationUser user) {
        return steps(user, null);
    }

    /**
     * As {@link #steps(OrganisationUser)}, during a sign-in whose
     * {@code challenge} sent a code: its step comes first, marked as sent.
     */
    public List<OrgAuthStep> steps(OrganisationUser user, @Nullable LoginChallenge challenge) {
        Instant now = Instant.now();
        Organisation organisation = user.getOrganisation();
        OrganisationAuthConfig config = authConfigService.configOf(organisation);
        Map<NotifyChannel, NotifyChannelBlock> blocks = availability.forOrganisation(organisation);
        Paths paths = new Paths(organisation);

        List<OrgAuthStep> steps = new ArrayList<>();
        if (challenge != null && (challenge.purpose() == VerificationPurpose.TWO_FACTOR
                || challenge.purpose() == VerificationPurpose.LOGIN_OTP)) {
            steps.add(new OrgAuthStep(OrgUserAction.OTP_NEEDED, Level.REQUIRED, Reason.SIGN_IN_CODE, null,
                    target(user, challenge.channel()), true, paths.challenge(), false));
        }
        if (user.isTemporaryPassword()) {
            steps.add(new OrgAuthStep(OrgUserAction.CHANGE_PASSWORD, Level.REQUIRED, Reason.TEMPORARY_PASSWORD,
                    null, null, false, paths.changePassword(), false));
        }
        if (hasMissingRequiredFields(user)) {
            // Advisory, as before: the profile can be completed after signing in.
            steps.add(new OrgAuthStep(OrgUserAction.UPDATE_PROFILE, Level.RECOMMENDED,
                    Reason.REQUIRED_PROFILE_FIELDS, null, null, false, paths.profile(), false));
        }
        addVerification(steps, user, config, blocks, VerificationChannel.EMAIL, challenge, paths, now);
        addVerification(steps, user, config, blocks, VerificationChannel.SMS, challenge, paths, now);
        addRecommendedAddresses(steps, user, config, blocks, paths);

        Set<OrgUserAction> hidden = hiddenUntilLater(user, now);
        return steps.stream()
                .filter(step -> !(step.dismissible() && hidden.contains(step.action())))
                .sorted(MOST_PRESSING_FIRST)
                .toList();
    }

    /** All listed actions the user must resolve, in a stable order: the {@code actions} field and token claim. */
    public List<OrgUserAction> of(OrganisationUser user) {
        return listed(steps(user));
    }

    /** The {@code actions} names of {@code steps}: only those older clients know. */
    public static List<OrgUserAction> listed(List<OrgAuthStep> steps) {
        return OrgAuthStep.listed(steps);
    }

    /** True when a step blocks the session: a temporary password, or a
     * verification that is required now and can be sent. */
    public boolean hasPendingGatingAction(OrganisationUser user) {
        if (user.isTemporaryPassword()) {
            return true;
        }
        boolean emailDue = verificationDueNow(user, VerificationChannel.EMAIL, Instant.now());
        boolean phoneDue = verificationDueNow(user, VerificationChannel.SMS, Instant.now());
        if (!emailDue && !phoneDue) {
            return false;
        }
        Map<NotifyChannel, NotifyChannelBlock> blocks = availability.forOrganisation(user.getOrganisation());
        return (emailDue && NotifyChannelAvailability.canRequire(blocks, NotifyChannel.EMAIL))
                || (phoneDue && NotifyChannelAvailability.canRequire(blocks, NotifyChannel.SMS));
    }

    /**
     * Whether the user's next password sign-in must verify the address on
     * {@code channel} first: it is demanded, its deadline has passed, and a code
     * can be sent. Without the last, demanding it would lock the user out.
     */
    public boolean verificationRequiredNow(OrganisationUser user, VerificationChannel channel) {
        return verificationDueNow(user, channel, Instant.now())
                && NotifyChannelAvailability.canRequire(availability.forOrganisation(user.getOrganisation()),
                        NotifyChannel.of(channel));
    }

    // --- verification -------------------------------------------------------

    private void addVerification(List<OrgAuthStep> steps, OrganisationUser user, OrganisationAuthConfig config,
                                 Map<NotifyChannel, NotifyChannelBlock> blocks, VerificationChannel channel,
                                 @Nullable LoginChallenge challenge, Paths paths, Instant now) {
        boolean email = channel == VerificationChannel.EMAIL;
        if ((email ? user.getPrimaryEmail() : user.getPrimaryPhone()) == null
                || (email ? user.isEmailVerified() : user.isPhoneVerified())) {
            return;
        }
        OrgUserAction action = email ? OrgUserAction.VERIFY_EMAIL : OrgUserAction.VERIFY_PHONE;
        NotifyChannel notifyChannel = NotifyChannel.of(channel);
        boolean demanded = email ? user.isRequireEmailVerificationAtNextLogin()
                : user.isRequirePhoneVerificationAtNextLogin();
        boolean sentNow = challenge != null && challenge.channel() == channel
                && challenge.purpose() == (email ? VerificationPurpose.EMAIL_VERIFICATION
                : VerificationPurpose.PHONE_VERIFICATION);
        Endpoint start = sentNow ? paths.challenge() : paths.requestVerification();

        if (demanded && NotifyChannelAvailability.canRequire(blocks, notifyChannel)) {
            Instant due = email ? user.getEmailVerificationDueAt() : user.getPhoneVerificationDueAt();
            boolean soon = due != null && now.isBefore(due);
            steps.add(new OrgAuthStep(action, soon ? Level.REQUIRED_SOON : Level.REQUIRED,
                    Reason.VERIFICATION_REQUIRED, soon ? due : null, target(user, channel), sentNow, start, false));
            return;
        }
        boolean offered = email
                ? config.isEmailVerificationEnabled() || config.isRequireEmailVerificationOnRegister()
                : config.isPhoneVerificationEnabled() || config.isRequirePhoneVerificationOnRegister();
        if ((demanded || offered) && !blocks.containsKey(notifyChannel)) {
            steps.add(new OrgAuthStep(action, Level.RECOMMENDED, Reason.VERIFICATION_RECOMMENDED, null,
                    target(user, channel), sentNow, start, true));
        }
    }

    private static boolean verificationDueNow(OrganisationUser user, VerificationChannel channel, Instant now) {
        boolean email = channel == VerificationChannel.EMAIL;
        boolean demanded = email ? user.isRequireEmailVerificationAtNextLogin()
                : user.isRequirePhoneVerificationAtNextLogin();
        boolean unverified = email
                ? user.getPrimaryEmail() != null && user.getEmailVerifiedAt() == null
                : user.getPrimaryPhone() != null && user.getPhoneVerifiedAt() == null;
        Instant due = email ? user.getEmailVerificationDueAt() : user.getPhoneVerificationDueAt();
        return demanded && unverified && (due == null || !now.isBefore(due));
    }

    // --- recommendations ----------------------------------------------------

    /** An address the user lacks, where the organisation uses one and can send to it. */
    private void addRecommendedAddresses(List<OrgAuthStep> steps, OrganisationUser user,
                                         OrganisationAuthConfig config,
                                         Map<NotifyChannel, NotifyChannelBlock> blocks, Paths paths) {
        Organisation organisation = user.getOrganisation();
        if (user.getEmails().isEmpty() && !blocks.containsKey(NotifyChannel.EMAIL)) {
            boolean signIn = config.isOtpLoginEnabled() && organisation.isEmailCanLogin();
            if (signIn || config.isPasswordResetEnabled() || config.isEmailVerificationEnabled()) {
                steps.add(new OrgAuthStep(OrgUserAction.ADD_EMAIL, Level.RECOMMENDED,
                        signIn ? Reason.NEW_SIGN_IN_METHOD : Reason.ACCOUNT_RECOVERY, null,
                        new Target(VerificationChannel.EMAIL, null, null), false, paths.addEmail(), true));
            }
        }
        if (user.getPhones().isEmpty() && !blocks.containsKey(NotifyChannel.SMS)) {
            boolean signIn = config.isOtpLoginEnabled() && organisation.isPhoneCanLogin();
            if (signIn || config.isPhoneVerificationEnabled()) {
                steps.add(new OrgAuthStep(OrgUserAction.ADD_PHONE, Level.RECOMMENDED,
                        signIn ? Reason.NEW_SIGN_IN_METHOD : Reason.ACCOUNT_RECOVERY, null,
                        new Target(VerificationChannel.SMS, null, null), false, paths.addPhone(), true));
            }
        }
    }

    private Set<OrgUserAction> hiddenUntilLater(OrganisationUser user, Instant now) {
        if (user.getId() == null) {
            return Set.of();
        }
        return dismissals.findByOrganisationUserId(user.getId()).stream()
                .filter(dismissal -> now.isBefore(dismissal.getDismissedUntil()))
                .map(OrgUserStepDismissal::getAction)
                .collect(Collectors.toUnmodifiableSet());
    }

    // --- helpers ------------------------------------------------------------

    private static Target target(OrganisationUser user, VerificationChannel channel) {
        if (channel == VerificationChannel.EMAIL) {
            return user.primaryEmail()
                    .map(e -> new Target(channel, e.getId(), Masking.email(e.getEmail())))
                    .orElse(new Target(channel, null, null));
        }
        return user.primaryPhone()
                .map(p -> new Target(channel, p.getId(), Masking.phone(p.getPhone())))
                .orElse(new Target(channel, null, null));
    }

    /** True when at least one required organisation user field has no value. */
    private boolean hasMissingRequiredFields(OrganisationUser user) {
        List<OrganisationUserField> required =
                fieldRepository.findByOrganisationIdAndRequiredTrue(user.getOrganisation().getId());
        if (required.isEmpty()) {
            return false;
        }
        Map<String, String> values = valueRepository.findByUserId(user.getId()).stream()
                .collect(Collectors.toMap(OrganisationUserFieldValue::getFieldKey,
                        OrganisationUserFieldValue::getFieldValue));
        return required.stream().anyMatch(field -> !values.containsKey(field.getKey()));
    }

    /** The endpoints steps point to, for one organisation. */
    private record Paths(String auth, String self) {
        Paths(Organisation organisation) {
            this("/" + organisation.getPlatform().getSlug() + "/auth",
                    "/" + organisation.getPlatform().getSlug() + "/organisations/" + organisation.getId()
                            + "/users/me");
        }

        /** A code sent during sign-in goes to /login/code, with the action token as the bearer token. */
        Endpoint challenge() {
            return new Endpoint("POST", auth + "/login/code");
        }

        Endpoint requestVerification() {
            return new Endpoint("POST", auth + "/verifications/request");
        }

        Endpoint changePassword() {
            return new Endpoint("POST", self + "/change-password");
        }

        Endpoint profile() {
            return new Endpoint("PATCH", self);
        }

        Endpoint addEmail() {
            return new Endpoint("POST", self + "/emails");
        }

        Endpoint addPhone() {
            return new Endpoint("POST", self + "/phones");
        }
    }
}

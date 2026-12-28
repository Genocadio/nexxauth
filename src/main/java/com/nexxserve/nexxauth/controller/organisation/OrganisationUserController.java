package com.nexxserve.nexxauth.controller.organisation;

import com.nexxserve.nexxauth.dto.response.OrganisationUserSummaryResponse;
import com.nexxserve.nexxauth.dto.response.PageResponse;
import com.nexxserve.nexxauth.dto.request.AddUserEmailRequest;
import com.nexxserve.nexxauth.dto.request.AddUserPhoneRequest;
import com.nexxserve.nexxauth.dto.request.ChangePasswordRequest;
import com.nexxserve.nexxauth.dto.request.OrgTwoFactorRequest;
import com.nexxserve.nexxauth.dto.request.CreateOrganisationUserRequest;
import com.nexxserve.nexxauth.dto.request.DeleteOwnAccountRequest;
import com.nexxserve.nexxauth.dto.request.DismissStepRequest;
import com.nexxserve.nexxauth.dto.response.OrgAuthResponse;
import com.nexxserve.nexxauth.dto.response.OrgAuthStep;
import com.nexxserve.nexxauth.entity.OrgUserAction;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.service.orgauth.OrganisationAuthService;
import com.nexxserve.nexxauth.service.orguser.OrgUserStepsService;
import com.nexxserve.nexxauth.util.RequestInfo;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.RequestHeader;
import com.nexxserve.nexxauth.dto.request.SendPasswordResetRequest;
import com.nexxserve.nexxauth.dto.request.SendUserVerificationRequest;
import com.nexxserve.nexxauth.dto.request.SetAddressVerifiedRequest;
import com.nexxserve.nexxauth.dto.request.UpdateOrganisationUserRequest;
import com.nexxserve.nexxauth.dto.request.UpdateOwnProfileRequest;
import com.nexxserve.nexxauth.dto.response.OrganisationUserResponse;
import com.nexxserve.nexxauth.dto.response.VerificationRequestResponse;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.security.OrgActor;
import com.nexxserve.nexxauth.security.OrgUserPrincipal;
import com.nexxserve.nexxauth.service.orguser.OrganisationUserAddressService;
import com.nexxserve.nexxauth.service.orguser.OrganisationUserDeletionService;
import com.nexxserve.nexxauth.service.orguser.OrganisationUserDirectory;
import com.nexxserve.nexxauth.service.orguser.OrganisationUserSelfService;
import com.nexxserve.nexxauth.service.orguser.OrganisationUserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Users of an organisation. Tokens may come from a platform user (current
 * behaviour: member reads, super user writes) or an organisation user, who is
 * gated by the permissions of their org roles. Every org user can read their
 * own profile via {@code /me} regardless of permissions.
 */
@RestController
@RequestMapping("/{slug}/organisations/{organisationId}/users")
public class OrganisationUserController {

    private final OrganisationUserService userService;
    private final OrganisationUserDirectory directory;
    private final OrganisationUserSelfService selfService;
    private final OrganisationUserAddressService addressService;
    private final OrganisationUserDeletionService deletionService;
    private final OrgUserStepsService stepsService;
    private final OrganisationAuthService authService;

    public OrganisationUserController(OrganisationUserService userService,
                                      OrganisationUserDirectory directory,
                                      OrganisationUserSelfService selfService,
                                      OrganisationUserAddressService addressService,
                                      OrganisationUserDeletionService deletionService,
                                      OrgUserStepsService stepsService,
                                      OrganisationAuthService authService) {
        this.stepsService = stepsService;
        this.authService = authService;
        this.userService = userService;
        this.directory = directory;
        this.selfService = selfService;
        this.addressService = addressService;
        this.deletionService = deletionService;
    }

    /** Oldest first, a page at a time; {@code status} and {@code search} narrow it in the database. */
    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_USER','READ_ONLY') or hasAuthority('PERM_ORGANISATION_USER_READ')")
    public PageResponse<OrganisationUserResponse> list(@PathVariable String slug,
                                                       @PathVariable Long organisationId,
                                                       @AuthenticationPrincipal OrgActor requester,
                                                       @RequestParam(required = false) String status,
                                                       @RequestParam(required = false) String search,
                                                       @RequestParam(defaultValue = "0") int page,
                                                       @RequestParam(defaultValue = "20") int size) {
        return directory.list(slug, organisationId, requester, status, search, page, size);
    }

    /** Account counts by state and by what is left to verify, for the whole organisation. */
    @GetMapping("/summary")
    @PreAuthorize("hasAnyRole('SUPER_USER','READ_ONLY') or hasAuthority('PERM_ORGANISATION_USER_READ')")
    public OrganisationUserSummaryResponse summary(@PathVariable String slug,
                                                   @PathVariable Long organisationId,
                                                   @AuthenticationPrincipal OrgActor requester) {
        return directory.summary(slug, organisationId, requester);
    }

    /** Self-service read: every org user can read their own profile. */
    @GetMapping("/me")
    public OrganisationUserResponse me(@PathVariable String slug,
                                       @PathVariable Long organisationId,
                                       @AuthenticationPrincipal OrgActor requester) {
        return selfService.me(slug, organisationId, requester);
    }

    /** Self-service profile update: every org user can update their own profile
     * (first/last name and metadata). Used to complete the UPDATE_PROFILE action
     * (e.g. filling values for required org user fields). */
    @PatchMapping("/me")
    public OrganisationUserResponse updateOwnProfile(@PathVariable String slug,
                                                     @PathVariable Long organisationId,
                                                     @AuthenticationPrincipal OrgActor requester,
                                                     @Valid @RequestBody UpdateOwnProfileRequest request) {
        return selfService.updateOwnProfile(slug, organisationId, requester, request);
    }

    /** Self-service password change: completes the CHANGE_PASSWORD action. Every
     * org user can change their own password; a temporary/forced password stays
     * in force until changed here. */
    // With the sign-in's action token (a temporary password), the sign-in goes
    // on: 200 with the session or the next step. With an access token, 204.
    @PostMapping("/me/change-password")
    public ResponseEntity<OrgAuthResponse> changePassword(
            @PathVariable String slug,
            @PathVariable Long organisationId,
            @AuthenticationPrincipal OrgActor requester,
            @RequestHeader(value = "X-Client-Id", required = false) String clientId,
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @Valid @RequestBody ChangePasswordRequest request,
            HttpServletRequest httpRequest) {
        OrganisationUser user = selfService.changePassword(slug, organisationId, requester, request);
        return authService.continueAfterStep(user, clientId, authHeader, RequestInfo.of(httpRequest))
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** The user's own two-step sign-in: a code at every password sign-in. The current password confirms it. */
    @PutMapping("/me/two-factor")
    public OrganisationUserResponse setTwoFactor(@PathVariable String slug, @PathVariable Long organisationId,
                                                 @AuthenticationPrincipal OrgActor requester,
                                                 @Valid @RequestBody OrgTwoFactorRequest request) {
        return selfService.setTwoFactor(slug, organisationId, requester, request);
    }

    /** What the signed-in user should still do, as a sign-in would answer now. */
    @GetMapping("/me/steps")
    public List<OrgAuthStep> steps(@PathVariable String slug, @PathVariable Long organisationId,
                                   @AuthenticationPrincipal OrgActor requester) {
        return stepsService.steps(slug, organisationId, requester);
    }

    /** Hides a recommended step for a while; answers with the steps left. Required steps cannot be dismissed. */
    @PostMapping("/me/steps/{action}/dismiss")
    public List<OrgAuthStep> dismissStep(@PathVariable String slug, @PathVariable Long organisationId,
                                         @PathVariable OrgUserAction action,
                                         @AuthenticationPrincipal OrgActor requester,
                                         @Valid @RequestBody(required = false) DismissStepRequest request) {
        return stepsService.dismiss(slug, organisationId, requester, action,
                request == null ? null : request.days());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('SUPER_USER') or hasAuthority('PERM_ORGANISATION_USER_CREATE')")
    public OrganisationUserResponse create(@PathVariable String slug,
                                           @PathVariable Long organisationId,
                                           @AuthenticationPrincipal OrgActor requester,
                                           @Valid @RequestBody CreateOrganisationUserRequest request) {
        return userService.create(slug, organisationId, requester, request);
    }

    @GetMapping("/{userId}")
    @PreAuthorize("hasAnyRole('SUPER_USER','READ_ONLY') or hasAuthority('PERM_ORGANISATION_USER_READ')")
    public OrganisationUserResponse get(@PathVariable String slug,
                                        @PathVariable Long organisationId,
                                        @PathVariable Long userId,
                                        @AuthenticationPrincipal OrgActor requester) {
        return userService.get(slug, organisationId, userId, requester);
    }

    @PatchMapping("/{userId}")
    @PreAuthorize("hasRole('SUPER_USER') or hasAuthority('PERM_ORGANISATION_USER_UPDATE')")
    public OrganisationUserResponse update(@PathVariable String slug,
                                           @PathVariable Long organisationId,
                                           @PathVariable Long userId,
                                           @AuthenticationPrincipal OrgActor requester,
                                           @Valid @RequestBody UpdateOrganisationUserRequest request) {
        return userService.update(slug, organisationId, userId, requester, request);
    }

    /** Send a one-time code to one of the caller's own addresses for the
     * re-authentication step of self-service deletion. */
    @PostMapping("/me/delete-code")
    public VerificationRequestResponse requestDeletionCode(@PathVariable String slug,
                                                           @PathVariable Long organisationId,
                                                           @AuthenticationPrincipal OrgActor requester,
                                                           @RequestBody(required = false) DeleteOwnAccountRequest request) {
        VerificationChannel channel = request != null ? request.resolvedChannel() : VerificationChannel.EMAIL;
        return deletionService.requestDeletionCode(slug, organisationId, requester, channel);
    }

    /** Self-service deletion. The body must contain a password or a code from
     * {@code /me/delete-code}; the bearer token alone is not enough. */
    @DeleteMapping("/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> deleteOwnAccount(@PathVariable String slug,
                                                 @PathVariable Long organisationId,
                                                 @AuthenticationPrincipal OrgActor requester,
                                                 @Valid @RequestBody(required = false) DeleteOwnAccountRequest request) {
        deletionService.deleteOwnAccount(slug, organisationId, requester, request);
        return ResponseEntity.noContent().build();
    }

    /** Admin undo of a soft delete; clears deleted_at so the user can sign in. */
    @PostMapping("/{userId}/restore")
    @PreAuthorize("hasRole('SUPER_USER') or hasAuthority('PERM_ORGANISATION_USER_UPDATE')")
    public OrganisationUserResponse restore(@PathVariable String slug,
                                            @PathVariable Long organisationId,
                                            @PathVariable Long userId,
                                            @AuthenticationPrincipal OrgActor requester) {
        return deletionService.restore(slug, organisationId, userId, requester);
    }

    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('SUPER_USER') or hasAuthority('PERM_ORGANISATION_USER_DELETE')")
    public ResponseEntity<Void> delete(@PathVariable String slug,
                                       @PathVariable Long organisationId,
                                       @PathVariable Long userId,
                                       @AuthenticationPrincipal OrgActor requester) {
        deletionService.delete(slug, organisationId, userId, requester);
        return ResponseEntity.noContent().build();
    }

    // -------------------------------------------------------------------------
    // User Email Management (Self-Service & Admin)
    // -------------------------------------------------------------------------

    @PostMapping("/me/emails")
    public OrganisationUserResponse addOwnEmail(@PathVariable String slug,
                                                @PathVariable Long organisationId,
                                                @AuthenticationPrincipal OrgActor requester,
                                                @Valid @RequestBody AddUserEmailRequest request) {
        Long userId = ((OrgUserPrincipal) requester).id();
        return addressService.addEmail(slug, organisationId, userId, requester, request);
    }

    @DeleteMapping("/me/emails/{emailId}")
    public OrganisationUserResponse deleteOwnEmail(@PathVariable String slug,
                                                   @PathVariable Long organisationId,
                                                   @PathVariable Long emailId,
                                                   @AuthenticationPrincipal OrgActor requester) {
        Long userId = ((OrgUserPrincipal) requester).id();
        return addressService.deleteEmail(slug, organisationId, userId, emailId, requester);
    }

    @PutMapping("/me/emails/{emailId}/primary")
    public OrganisationUserResponse setOwnPrimaryEmail(@PathVariable String slug,
                                                       @PathVariable Long organisationId,
                                                       @PathVariable Long emailId,
                                                       @AuthenticationPrincipal OrgActor requester) {
        Long userId = ((OrgUserPrincipal) requester).id();
        return addressService.setPrimaryEmail(slug, organisationId, userId, emailId, requester);
    }

    @PostMapping("/{userId}/emails")
    @PreAuthorize("hasRole('SUPER_USER') or hasAuthority('PERM_ORGANISATION_USER_UPDATE')")
    public OrganisationUserResponse addEmail(@PathVariable String slug,
                                             @PathVariable Long organisationId,
                                             @PathVariable Long userId,
                                             @AuthenticationPrincipal OrgActor requester,
                                             @Valid @RequestBody AddUserEmailRequest request) {
        return addressService.addEmail(slug, organisationId, userId, requester, request);
    }

    @DeleteMapping("/{userId}/emails/{emailId}")
    @PreAuthorize("hasRole('SUPER_USER') or hasAuthority('PERM_ORGANISATION_USER_UPDATE')")
    public OrganisationUserResponse deleteEmail(@PathVariable String slug,
                                                @PathVariable Long organisationId,
                                                @PathVariable Long userId,
                                                @PathVariable Long emailId,
                                                @AuthenticationPrincipal OrgActor requester) {
        return addressService.deleteEmail(slug, organisationId, userId, emailId, requester);
    }

    @PutMapping("/{userId}/emails/{emailId}/primary")
    @PreAuthorize("hasRole('SUPER_USER') or hasAuthority('PERM_ORGANISATION_USER_UPDATE')")
    public OrganisationUserResponse setPrimaryEmail(@PathVariable String slug,
                                                    @PathVariable Long organisationId,
                                                    @PathVariable Long userId,
                                                    @PathVariable Long emailId,
                                                    @AuthenticationPrincipal OrgActor requester) {
        return addressService.setPrimaryEmail(slug, organisationId, userId, emailId, requester);
    }

    // -------------------------------------------------------------------------
    // User Phone Management (Self-Service & Admin)
    // -------------------------------------------------------------------------

    @PostMapping("/me/phones")
    public OrganisationUserResponse addOwnPhone(@PathVariable String slug,
                                                @PathVariable Long organisationId,
                                                @AuthenticationPrincipal OrgActor requester,
                                                @Valid @RequestBody AddUserPhoneRequest request) {
        Long userId = ((OrgUserPrincipal) requester).id();
        return addressService.addPhone(slug, organisationId, userId, requester, request);
    }

    @DeleteMapping("/me/phones/{phoneId}")
    public OrganisationUserResponse deleteOwnPhone(@PathVariable String slug,
                                                   @PathVariable Long organisationId,
                                                   @PathVariable Long phoneId,
                                                   @AuthenticationPrincipal OrgActor requester) {
        Long userId = ((OrgUserPrincipal) requester).id();
        return addressService.deletePhone(slug, organisationId, userId, phoneId, requester);
    }

    @PutMapping("/me/phones/{phoneId}/primary")
    public OrganisationUserResponse setOwnPrimaryPhone(@PathVariable String slug,
                                                       @PathVariable Long organisationId,
                                                       @PathVariable Long phoneId,
                                                       @AuthenticationPrincipal OrgActor requester) {
        Long userId = ((OrgUserPrincipal) requester).id();
        return addressService.setPrimaryPhone(slug, organisationId, userId, phoneId, requester);
    }

    @PostMapping("/{userId}/phones")
    @PreAuthorize("hasRole('SUPER_USER') or hasAuthority('PERM_ORGANISATION_USER_UPDATE')")
    public OrganisationUserResponse addPhone(@PathVariable String slug,
                                             @PathVariable Long organisationId,
                                             @PathVariable Long userId,
                                             @AuthenticationPrincipal OrgActor requester,
                                             @Valid @RequestBody AddUserPhoneRequest request) {
        return addressService.addPhone(slug, organisationId, userId, requester, request);
    }

    @DeleteMapping("/{userId}/phones/{phoneId}")
    @PreAuthorize("hasRole('SUPER_USER') or hasAuthority('PERM_ORGANISATION_USER_UPDATE')")
    public OrganisationUserResponse deletePhone(@PathVariable String slug,
                                                @PathVariable Long organisationId,
                                                @PathVariable Long userId,
                                                @PathVariable Long phoneId,
                                                @AuthenticationPrincipal OrgActor requester) {
        return addressService.deletePhone(slug, organisationId, userId, phoneId, requester);
    }

    @PutMapping("/{userId}/phones/{phoneId}/primary")
    @PreAuthorize("hasRole('SUPER_USER') or hasAuthority('PERM_ORGANISATION_USER_UPDATE')")
    public OrganisationUserResponse setPrimaryPhone(@PathVariable String slug,
                                                    @PathVariable Long organisationId,
                                                    @PathVariable Long userId,
                                                    @PathVariable Long phoneId,
                                                    @AuthenticationPrincipal OrgActor requester) {
        return addressService.setPrimaryPhone(slug, organisationId, userId, phoneId, requester);
    }

    /** Administrator-triggered verification send for one of the user's own
     * addresses, so an unverified email or phone can be proven now instead of
     * waiting for the user's next sign-in. */
    @PostMapping("/{userId}/verifications")
    @PreAuthorize("hasRole('SUPER_USER') or hasAuthority('PERM_ORGANISATION_USER_UPDATE')")
    public VerificationRequestResponse sendVerification(@PathVariable String slug,
                                                        @PathVariable Long organisationId,
                                                        @PathVariable Long userId,
                                                        @AuthenticationPrincipal OrgActor requester,
                                                        @Valid @RequestBody SendUserVerificationRequest request) {
        return addressService.sendVerification(slug, organisationId, userId, requester, request);
    }

    /** Sends the user a password reset so they choose their own password. */
    @PostMapping("/{userId}/password-reset")
    @PreAuthorize("hasRole('SUPER_USER') or hasAuthority('PERM_ORGANISATION_USER_UPDATE')")
    public VerificationRequestResponse sendPasswordReset(@PathVariable String slug,
                                                        @PathVariable Long organisationId,
                                                        @PathVariable Long userId,
                                                        @AuthenticationPrincipal OrgActor requester,
                                                        @Valid @RequestBody(required = false) SendPasswordResetRequest request) {
        return addressService.sendPasswordReset(slug, organisationId, userId, requester,
                request != null ? request : new SendPasswordResetRequest(null, null, null));
    }

    /** Manual override of an email's verified state (no proof of ownership). */
    @PatchMapping("/{userId}/emails/{emailId}/verified")
    @PreAuthorize("hasRole('SUPER_USER') or hasAuthority('PERM_ORGANISATION_USER_UPDATE')")
    public OrganisationUserResponse setEmailVerified(@PathVariable String slug,
                                                    @PathVariable Long organisationId,
                                                    @PathVariable Long userId,
                                                    @PathVariable Long emailId,
                                                    @AuthenticationPrincipal OrgActor requester,
                                                    @Valid @RequestBody SetAddressVerifiedRequest request) {
        return addressService.setAddressVerified(slug, organisationId, userId, emailId, true,
                Boolean.TRUE.equals(request.verified()), requester);
    }

    /** Manual override of a phone's verified state (no proof of ownership). */
    @PatchMapping("/{userId}/phones/{phoneId}/verified")
    @PreAuthorize("hasRole('SUPER_USER') or hasAuthority('PERM_ORGANISATION_USER_UPDATE')")
    public OrganisationUserResponse setPhoneVerified(@PathVariable String slug,
                                                    @PathVariable Long organisationId,
                                                    @PathVariable Long userId,
                                                    @PathVariable Long phoneId,
                                                    @AuthenticationPrincipal OrgActor requester,
                                                    @Valid @RequestBody SetAddressVerifiedRequest request) {
        return addressService.setAddressVerified(slug, organisationId, userId, phoneId, false,
                Boolean.TRUE.equals(request.verified()), requester);
    }
}

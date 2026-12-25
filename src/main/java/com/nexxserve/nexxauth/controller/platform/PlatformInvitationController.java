package com.nexxserve.nexxauth.controller.platform;

import com.nexxserve.nexxauth.dto.request.InvitationTokenRequest;
import com.nexxserve.nexxauth.dto.request.InviteMemberRequest;
import com.nexxserve.nexxauth.dto.response.InvitationPreviewResponse;
import com.nexxserve.nexxauth.dto.response.PlatformInvitationResponse;
import com.nexxserve.nexxauth.dto.response.PlatformMembershipSummary;
import com.nexxserve.nexxauth.dto.response.SentInvitationResponse;
import com.nexxserve.nexxauth.security.AuthenticatedUser;
import com.nexxserve.nexxauth.service.platform.PlatformInvitationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Platform invitations: managed by the platform's super users under
 * {@code /{slug}/invitations}, answered by the invitee under
 * {@code /invitations} with the link's token in the body.
 */
@RestController
public class PlatformInvitationController {

    private final PlatformInvitationService invitationService;

    public PlatformInvitationController(PlatformInvitationService invitationService) {
        this.invitationService = invitationService;
    }

    @PostMapping("/{slug}/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('SUPER_USER')")
    public SentInvitationResponse send(@PathVariable String slug,
                                       @AuthenticationPrincipal AuthenticatedUser requester,
                                       @Valid @RequestBody InviteMemberRequest request) {
        return invitationService.send(slug, request, requester);
    }

    @GetMapping("/{slug}/invitations")
    @PreAuthorize("hasRole('SUPER_USER')")
    public List<PlatformInvitationResponse> list(@PathVariable String slug,
                                                 @AuthenticationPrincipal AuthenticatedUser requester) {
        return invitationService.list(slug, requester);
    }

    @PostMapping("/{slug}/invitations/{invitationId}/resend")
    @PreAuthorize("hasRole('SUPER_USER')")
    public SentInvitationResponse resend(@PathVariable String slug, @PathVariable Long invitationId,
                                         @AuthenticationPrincipal AuthenticatedUser requester) {
        return invitationService.resend(slug, invitationId, requester);
    }

    @DeleteMapping("/{slug}/invitations/{invitationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('SUPER_USER')")
    public void revoke(@PathVariable String slug, @PathVariable Long invitationId,
                       @AuthenticationPrincipal AuthenticatedUser requester) {
        invitationService.revoke(slug, invitationId, requester);
    }

    /** Public: what an invitation link is for. */
    @PostMapping("/invitations/preview")
    public InvitationPreviewResponse preview(@Valid @RequestBody InvitationTokenRequest request) {
        return invitationService.preview(request.token());
    }

    @PostMapping("/invitations/accept")
    public PlatformMembershipSummary accept(@AuthenticationPrincipal AuthenticatedUser requester,
                                            @Valid @RequestBody InvitationTokenRequest request) {
        return invitationService.accept(request.token(), requester);
    }

    @PostMapping("/invitations/decline")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decline(@AuthenticationPrincipal AuthenticatedUser requester,
                        @Valid @RequestBody InvitationTokenRequest request) {
        invitationService.decline(request.token(), requester);
    }
}

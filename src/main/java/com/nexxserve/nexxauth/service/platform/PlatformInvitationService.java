package com.nexxserve.nexxauth.service.platform;

import com.nexxserve.nexxauth.dto.request.InviteMemberRequest;
import com.nexxserve.nexxauth.dto.response.InvitationPreviewResponse;
import com.nexxserve.nexxauth.dto.response.PlatformInvitationResponse;
import com.nexxserve.nexxauth.dto.response.PlatformMembershipSummary;
import com.nexxserve.nexxauth.dto.response.SentInvitationResponse;
import com.nexxserve.nexxauth.entity.InvitationStatus;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.entity.PlatformInvitation;
import com.nexxserve.nexxauth.entity.PlatformMembership;
import com.nexxserve.nexxauth.entity.PlatformUser;
import com.nexxserve.nexxauth.entity.Role;
import com.nexxserve.nexxauth.exception.ConflictException;
import com.nexxserve.nexxauth.exception.ForbiddenException;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.mapper.PlatformUserMapper;
import com.nexxserve.nexxauth.repository.PlatformInvitationRepository;
import com.nexxserve.nexxauth.repository.PlatformMembershipRepository;
import com.nexxserve.nexxauth.repository.PlatformUserRepository;
import com.nexxserve.nexxauth.security.AuthenticatedUser;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.util.Emails;
import com.nexxserve.nexxauth.util.Hashes;
import com.nexxserve.nexxauth.util.RefreshTokens;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Invitations to join a platform. A super user invites an email with a role
 * and gets a single-use link to share; the account with that email answers it
 * signed in. Sending says the same whether or not the email has an account,
 * and an answer needs both the link's secret token and the invited email.
 */
@Service
public class PlatformInvitationService {

    static final Duration TTL = Duration.ofDays(7);
    static final int MAX_OPEN_PER_PLATFORM = 50;

    private static final String INVALID = "This invitation is invalid or has expired";

    private final PlatformInvitationRepository invitationRepository;
    private final PlatformMembershipRepository membershipRepository;
    private final PlatformUserRepository platformUserRepository;
    private final PlatformMemberships memberships;
    private final PlatformAccess platformAccess;
    private final PlatformUserMapper mapper;
    private final AuthAuditService audit;

    public PlatformInvitationService(PlatformInvitationRepository invitationRepository,
                                     PlatformMembershipRepository membershipRepository,
                                     PlatformUserRepository platformUserRepository,
                                     PlatformMemberships memberships, PlatformAccess platformAccess,
                                     PlatformUserMapper mapper, AuthAuditService audit) {
        this.invitationRepository = invitationRepository;
        this.membershipRepository = membershipRepository;
        this.platformUserRepository = platformUserRepository;
        this.memberships = memberships;
        this.platformAccess = platformAccess;
        this.mapper = mapper;
        this.audit = audit;
    }

    /** Invites {@code email}, replacing an earlier pending invitation to it. */
    @Transactional
    public SentInvitationResponse send(String slug, InviteMemberRequest request, AuthenticatedUser requester) {
        Platform platform = platformAccess.findPlatform(slug);
        platformAccess.requireSuperUser(platform, requester);
        String email = Emails.normalize(request.email());
        if (membershipRepository.existsByPlatformIdAndPlatformUserEmail(platform.getId(), email)) {
            throw new ConflictException("This person is already a member of the platform");
        }
        Instant now = Instant.now();
        invitationRepository.findByPlatformIdAndEmailAndStatus(platform.getId(), email, InvitationStatus.PENDING)
                .forEach(earlier -> close(earlier, InvitationStatus.REVOKED, now));
        if (invitationRepository.countOpen(platform.getId(), now) >= MAX_OPEN_PER_PLATFORM) {
            throw new ConflictException("This platform has too many pending invitations; revoke some first");
        }
        PlatformInvitation invitation = new PlatformInvitation();
        invitation.setPlatform(platform);
        invitation.setEmail(email);
        invitation.setRole(request.role() != null ? request.role() : Role.READ_ONLY);
        invitation.setInvitedBy(platformUserRepository.getReferenceById(requester.id()));
        String token = issueToken(invitation, now);
        audit.logPlatform(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.PLATFORM_INVITATION_SENT,
                requester.email(), platform, email + " as " + invitation.getRole());
        return new SentInvitationResponse(mapper.toResponse(invitation), token);
    }

    /** The platform's pending invitations, newest first (expired ones included). */
    @Transactional(readOnly = true)
    public List<PlatformInvitationResponse> list(String slug, AuthenticatedUser requester) {
        Platform platform = platformAccess.findPlatform(slug);
        platformAccess.requireSuperUser(platform, requester);
        return invitationRepository.findByPlatformIdAndStatusOrderByCreatedAtDesc(platform.getId(),
                        InvitationStatus.PENDING).stream()
                .map(mapper::toResponse)
                .toList();
    }

    /** A new link and expiry for a pending invitation; the old link stops working. */
    @Transactional
    public SentInvitationResponse resend(String slug, Long invitationId, AuthenticatedUser requester) {
        PlatformInvitation invitation = pendingOf(slug, invitationId, requester);
        String token = issueToken(invitation, Instant.now());
        audit.logPlatform(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.PLATFORM_INVITATION_SENT,
                requester.email(), invitation.getPlatform(), invitation.getEmail() + " (re-sent)");
        return new SentInvitationResponse(mapper.toResponse(invitation), token);
    }

    @Transactional
    public void revoke(String slug, Long invitationId, AuthenticatedUser requester) {
        PlatformInvitation invitation = pendingOf(slug, invitationId, requester);
        close(invitation, InvitationStatus.REVOKED, Instant.now());
        audit.logPlatform(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.PLATFORM_INVITATION_REVOKED,
                requester.email(), invitation.getPlatform(), invitation.getEmail());
    }

    /** What an open invitation link is for; anything else is "invalid or expired". */
    @Transactional(readOnly = true)
    public InvitationPreviewResponse preview(String token) {
        return mapper.toPreview(invitationRepository.findByTokenHash(Hashes.sha256Hex(token))
                .filter(invitation -> invitation.isOpen(Instant.now()))
                .orElseThrow(() -> new ResourceNotFoundException(INVALID)));
    }

    /** Joins the platform with the invited role. The signed-in account must
     * be the one the invitation was sent to. */
    @Transactional
    public PlatformMembershipSummary accept(String token, AuthenticatedUser requester) {
        PlatformInvitation invitation = open(token);
        PlatformUser account = invitee(invitation, requester);
        Platform platform = invitation.getPlatform();
        PlatformMembership membership = membershipRepository
                .findByPlatformIdAndPlatformUserId(platform.getId(), account.getId())
                .orElseGet(() -> memberships.join(platform, account, invitation.getRole()));
        close(invitation, InvitationStatus.ACCEPTED, Instant.now());
        audit.logPlatform(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.PLATFORM_INVITATION_ACCEPTED,
                account.getEmail(), platform, membership.getRole().name());
        return mapper.toSummary(membership);
    }

    @Transactional
    public void decline(String token, AuthenticatedUser requester) {
        PlatformInvitation invitation = open(token);
        PlatformUser account = invitee(invitation, requester);
        close(invitation, InvitationStatus.DECLINED, Instant.now());
        audit.logPlatform(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.PLATFORM_INVITATION_DECLINED,
                account.getEmail(), invitation.getPlatform(), null);
    }

    private String issueToken(PlatformInvitation invitation, Instant now) {
        String token = RefreshTokens.generateRaw();
        invitation.setTokenHash(Hashes.sha256Hex(token));
        invitation.setExpiresAt(now.plus(TTL));
        invitationRepository.save(invitation);
        return token;
    }

    /** The open invitation behind {@code token}, row-locked for answering;
     * one message for unknown, used, revoked and expired alike. */
    private PlatformInvitation open(String token) {
        return invitationRepository.findLockedByTokenHash(Hashes.sha256Hex(token))
                .filter(invitation -> invitation.isOpen(Instant.now()))
                .orElseThrow(() -> new ResourceNotFoundException(INVALID));
    }

    private PlatformUser invitee(PlatformInvitation invitation, AuthenticatedUser requester) {
        PlatformAccess.requireAccount(requester);
        PlatformUser account = platformUserRepository.findById(requester.id())
                .orElseThrow(() -> ResourceNotFoundException.of("User", requester.id()));
        if (!account.getEmail().equals(invitation.getEmail())) {
            throw new ForbiddenException("This invitation was sent to a different email address; "
                    + "sign in with that address to answer it");
        }
        return account;
    }

    private PlatformInvitation pendingOf(String slug, Long invitationId, AuthenticatedUser requester) {
        Platform platform = platformAccess.findPlatform(slug);
        platformAccess.requireSuperUser(platform, requester);
        return invitationRepository.findByIdAndPlatformId(invitationId, platform.getId())
                .filter(invitation -> invitation.getStatus() == InvitationStatus.PENDING)
                .orElseThrow(() -> ResourceNotFoundException.of("Invitation", invitationId));
    }

    private void close(PlatformInvitation invitation, InvitationStatus status, Instant now) {
        invitation.setStatus(status);
        invitation.setRespondedAt(now);
        invitationRepository.save(invitation);
    }
}

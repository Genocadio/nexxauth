package com.nexxserve.nexxauth.service.platform;

import com.nexxserve.nexxauth.dto.response.EmailVerificationPending;
import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.entity.PlatformUser;
import com.nexxserve.nexxauth.entity.PlatformUserCode;
import com.nexxserve.nexxauth.entity.PlatformUserCodePurpose;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.exception.ServiceUnavailableException;
import com.nexxserve.nexxauth.repository.PlatformUserCodeRepository;
import com.nexxserve.nexxauth.service.notify.NexxnotifyClient;
import com.nexxserve.nexxauth.service.notify.NotificationSendException;
import com.nexxserve.nexxauth.service.notify.NotifyChannelAvailability;
import com.nexxserve.nexxauth.util.Hashes;
import com.nexxserve.nexxauth.util.Masking;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * One-time codes emailed to console (platform) accounts: to prove the
 * account's email before its first tokens, and to choose a new password for a
 * forgotten one. Both exist only while NexxNotify's shared setup can send
 * email, so a deployment without email never locks anyone out.
 *
 * <p>Codes are six digits, kept only as hashes, valid for {@link #TTL}, and
 * spent after {@link #MAX_ATTEMPTS} wrong tries; a new one can be sent every
 * {@link #RESEND_INTERVAL}. An email verification is bound to a random ticket
 * returned to the sign-in that asked for it, so only that sign-in can finish it.
 */
@Service
public class PlatformEmailCodes {

    static final Duration TTL = Duration.ofMinutes(10);
    static final Duration RESEND_INTERVAL = Duration.ofSeconds(60);
    static final int MAX_ATTEMPTS = 5;
    private static final Duration CAPABILITY_CACHE = Duration.ofSeconds(30);

    private final PlatformUserCodeRepository codes;
    private final NexxnotifyClient nexxnotify;
    private final NotifyChannelAvailability availability;
    private final SecureRandom random = new SecureRandom();
    private Clock clock = Clock.systemUTC();

    private volatile Instant emailCheckedAt = Instant.EPOCH;
    private volatile boolean emailCanSend;

    public PlatformEmailCodes(PlatformUserCodeRepository codes, NexxnotifyClient nexxnotify,
                              NotifyChannelAvailability availability) {
        this.codes = codes;
        this.nexxnotify = nexxnotify;
        this.availability = availability;
    }

    /** Tests move time. */
    @Autowired(required = false)
    void setClock(Clock clock) {
        this.clock = clock;
    }

    /**
     * Whether console accounts verify their email and can reset a forgotten
     * password: NexxNotify's shared setup can send email. Asked on public
     * pages, so the answer is kept for a short while.
     */
    public boolean emailAvailable() {
        Instant now = clock.instant();
        if (now.isAfter(emailCheckedAt.plus(CAPABILITY_CACHE))) {
            emailCanSend = nexxnotify.isConfigured() && availability.systemCanSend(NotifyChannel.EMAIL);
            emailCheckedAt = now;
        }
        return emailCanSend;
    }

    /**
     * Emails a verification code to {@code user} and returns the ticket that
     * completes it. Within the resend interval no new code is sent: the one
     * already on its way stays valid and the new ticket finishes it.
     */
    public EmailVerificationPending startVerification(PlatformUser user) {
        Instant now = clock.instant();
        String ticket = randomTicket();
        PlatformUserCode code = live(user, PlatformUserCodePurpose.EMAIL_VERIFICATION, now)
                .filter(existing -> !resendAllowed(existing, now))
                .orElse(null);
        if (code == null) {
            code = issue(user, PlatformUserCodePurpose.EMAIL_VERIFICATION, now);
        }
        code.setTicketHash(Hashes.sha256Base64(ticket));
        codes.save(code);
        return pending(user, code, ticket, now);
    }

    /** Sends a new code for the verification {@code ticket} belongs to; the ticket stays the same. */
    public EmailVerificationPending resendVerification(String ticket) {
        Instant now = clock.instant();
        PlatformUserCode code = byTicket(ticket, now);
        if (!resendAllowed(code, now)) {
            throw new BadRequestException("Please wait before asking for another code");
        }
        PlatformUser user = code.getPlatformUser();
        PlatformUserCode fresh = issue(user, PlatformUserCodePurpose.EMAIL_VERIFICATION, now);
        fresh.setTicketHash(code.getTicketHash());
        codes.save(fresh);
        return pending(user, fresh, ticket, now);
    }

    /**
     * Checks {@code submitted} against the verification {@code ticket} belongs
     * to and returns the account it proves; the code is spent. A wrong code
     * counts against the code's tries, saved even though this throws.
     */
    public PlatformUser completeVerification(String ticket, String submitted) {
        Instant now = clock.instant();
        PlatformUserCode code = byTicket(ticket, now);
        check(code, submitted);
        PlatformUser user = code.getPlatformUser();
        codes.delete(code);
        return user;
    }

    /**
     * Emails a password-reset code to {@code user}, unless one was sent within
     * the resend interval. Says nothing back: the caller answers the same
     * whether or not the account exists.
     */
    public void sendPasswordReset(PlatformUser user) {
        Instant now = clock.instant();
        boolean recent = live(user, PlatformUserCodePurpose.PASSWORD_RESET, now)
                .filter(existing -> !resendAllowed(existing, now)).isPresent();
        if (!recent) {
            codes.save(issue(user, PlatformUserCodePurpose.PASSWORD_RESET, now));
        }
    }

    /** Checks a password-reset code for {@code user} and spends it. */
    public void completePasswordReset(PlatformUser user, String submitted) {
        Instant now = clock.instant();
        PlatformUserCode code = live(user, PlatformUserCodePurpose.PASSWORD_RESET, now)
                .orElseThrow(PlatformEmailCodes::invalid);
        check(code, submitted);
        codes.delete(code);
    }

    // --- internals ----------------------------------------------------------

    /** Replaces any code for the purpose with a new one and emails it. */
    private PlatformUserCode issue(PlatformUser user, PlatformUserCodePurpose purpose, Instant now) {
        String value = String.format("%06d", random.nextInt(1_000_000));
        codes.findByPlatformUserIdAndPurpose(user.getId(), purpose).ifPresent(old -> {
            codes.delete(old);
            codes.flush();
        });
        PlatformUserCode code = new PlatformUserCode();
        code.setPlatformUser(user);
        code.setPurpose(purpose);
        code.setCodeHash(Hashes.sha256Base64(value));
        code.setExpiresAt(now.plus(TTL));
        code.setAttempts(0);
        try {
            nexxnotify.sendForPlatformUser(user.getEmail(), value);
        } catch (NotificationSendException e) {
            throw new ServiceUnavailableException("The code could not be emailed: " + e.getMessage());
        }
        return code;
    }

    private Optional<PlatformUserCode> live(PlatformUser user, PlatformUserCodePurpose purpose, Instant now) {
        return codes.findByPlatformUserIdAndPurpose(user.getId(), purpose)
                .filter(code -> code.getExpiresAt().isAfter(now) && code.getAttempts() < MAX_ATTEMPTS);
    }

    private PlatformUserCode byTicket(String ticket, Instant now) {
        PlatformUserCode code = codes.findByTicketHashAndPurpose(Hashes.sha256Base64(ticket),
                        PlatformUserCodePurpose.EMAIL_VERIFICATION)
                .orElseThrow(() -> new BadRequestException("This verification has ended; sign in again"));
        if (!code.getExpiresAt().isAfter(now) || code.getAttempts() >= MAX_ATTEMPTS) {
            throw new BadRequestException("This code has expired; sign in again for a new one");
        }
        return code;
    }

    /** A wrong code uses up one try; the last one spends the code. */
    private void check(PlatformUserCode code, String submitted) {
        boolean ok = submitted != null && MessageDigest.isEqual(
                Hashes.sha256Base64(submitted.trim()).getBytes(StandardCharsets.UTF_8),
                code.getCodeHash().getBytes(StandardCharsets.UTF_8));
        if (!ok) {
            code.setAttempts(code.getAttempts() + 1);
            codes.save(code);
            throw invalid();
        }
    }

    private boolean resendAllowed(PlatformUserCode code, Instant now) {
        Instant sent = code.getExpiresAt().minus(TTL);
        return !now.isBefore(sent.plus(RESEND_INTERVAL));
    }

    private EmailVerificationPending pending(PlatformUser user, PlatformUserCode code, String ticket, Instant now) {
        Instant sent = code.getExpiresAt().minus(TTL);
        long resendIn = Math.max(0, Duration.between(now, sent.plus(RESEND_INTERVAL)).toSeconds());
        // A proven email can only be getting a code as the two-step sign-in.
        EmailVerificationPending.Reason reason = user.getEmailVerifiedAt() == null
                ? EmailVerificationPending.Reason.VERIFY_EMAIL : EmailVerificationPending.Reason.SIGN_IN_CODE;
        return new EmailVerificationPending(ticket, maskEmail(user.getEmail()),
                Duration.between(now, code.getExpiresAt()).toSeconds(), resendIn, reason);
    }

    private String randomTicket() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static BadRequestException invalid() {
        return new BadRequestException("The code is wrong or has expired");
    }

    static String maskEmail(String email) {
        return Masking.email(email);
    }
}

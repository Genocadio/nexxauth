package com.nexxserve.nexxauth.service.platform;

import com.nexxserve.nexxauth.dto.response.AuthenticatorChallenge;
import com.nexxserve.nexxauth.dto.response.AuthenticatorSetupResponse;
import com.nexxserve.nexxauth.entity.PlatformUser;
import com.nexxserve.nexxauth.entity.PlatformUserAuthenticator;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.repository.PlatformUserAuthenticatorRepository;
import com.nexxserve.nexxauth.security.jwt.SigningKeyCipher;
import com.nexxserve.nexxauth.util.Hashes;
import com.nexxserve.nexxauth.util.Totp;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import org.springframework.stereotype.Service;

/**
 * Authenticator-app (TOTP) sign-in for console accounts: setting it up,
 * recovery codes, and the sign-in step that waits for a code. The secret is
 * sealed with the signing-key cipher and bound to the account.
 */
@Service
public class PlatformAuthenticators {

    static final String ISSUER = "NexxAuth";
    static final int RECOVERY_CODES = 10;
    static final Duration TICKET_TTL = Duration.ofMinutes(5);
    static final int MAX_ATTEMPTS = 5;
    private static final int SECRET_BYTES = 20;

    private final PlatformUserAuthenticatorRepository authenticators;
    private final SigningKeyCipher cipher;
    private final SecureRandom random = new SecureRandom();
    private Clock clock = Clock.systemUTC();

    public PlatformAuthenticators(PlatformUserAuthenticatorRepository authenticators, SigningKeyCipher cipher) {
        this.authenticators = authenticators;
        this.cipher = cipher;
    }

    /** For tests: codes are checked against this clock. */
    void useClock(Clock clock) {
        this.clock = clock;
    }

    public boolean enabled(Long userId) {
        return authenticators.existsByPlatformUserIdAndEnabledAtIsNotNull(userId);
    }

    /** How many recovery codes are left; 0 without an authenticator. */
    public int recoveryCodesLeft(Long userId) {
        return authenticators.findByPlatformUserId(userId).filter(PlatformUserAuthenticator::isEnabled)
                .map(a -> hashes(a).size()).orElse(0);
    }

    /**
     * A new secret for {@code user}, replacing one being set up. It is used
     * only once {@link #confirm} sees a code from it; an authenticator that is
     * already on has to be removed first.
     */
    public AuthenticatorSetupResponse begin(PlatformUser user) {
        PlatformUserAuthenticator authenticator = authenticators.findByPlatformUserId(user.getId())
                .orElseGet(PlatformUserAuthenticator::new);
        if (authenticator.isEnabled()) {
            throw new BadRequestException("An authenticator app is already set up: remove it first");
        }
        byte[] secret = new byte[SECRET_BYTES];
        random.nextBytes(secret);
        String base32 = Totp.base32(secret);
        authenticator.setPlatformUser(user);
        authenticator.setSecret(cipher.encrypt(base32, associatedData(user)));
        authenticator.setLastStep(null);
        authenticators.save(authenticator);
        String label = URLEncoder.encode(ISSUER + ":" + user.getEmail(), StandardCharsets.UTF_8).replace("+", "%20");
        String uri = "otpauth://totp/" + label + "?secret=" + base32 + "&issuer=" + ISSUER
                + "&algorithm=SHA1&digits=" + Totp.DIGITS + "&period=" + Totp.STEP_SECONDS;
        return new AuthenticatorSetupResponse(base32, uri);
    }

    /** Finishes the setup with a first code; returns the recovery codes, shown once. */
    public List<String> confirm(PlatformUser user, String code) {
        PlatformUserAuthenticator authenticator = authenticators.findByPlatformUserId(user.getId())
                .filter(a -> !a.isEnabled())
                .orElseThrow(() -> new BadRequestException("Start the setup first"));
        OptionalLong step = match(authenticator, user, code);
        if (step.isEmpty()) {
            throw new BadRequestException("That code is wrong: check the time on your phone and try the next one");
        }
        authenticator.setLastStep(step.getAsLong());
        authenticator.setEnabledAt(clock.instant());
        List<String> codes = newRecoveryCodes(authenticator);
        authenticators.save(authenticator);
        return codes;
    }

    /** New recovery codes; the old ones stop working. */
    public List<String> replaceRecoveryCodes(PlatformUser user) {
        PlatformUserAuthenticator authenticator = authenticators.findByPlatformUserId(user.getId())
                .filter(PlatformUserAuthenticator::isEnabled)
                .orElseThrow(() -> new BadRequestException("No authenticator app is set up"));
        List<String> codes = newRecoveryCodes(authenticator);
        authenticators.save(authenticator);
        return codes;
    }

    /** Removes the authenticator (or a setup in progress). */
    public boolean remove(PlatformUser user) {
        Optional<PlatformUserAuthenticator> authenticator = authenticators.findByPlatformUserId(user.getId());
        authenticator.ifPresent(authenticators::delete);
        return authenticator.filter(PlatformUserAuthenticator::isEnabled).isPresent();
    }

    /** A sign-in that waits for a code from the app: its ticket, which replaces any earlier one. */
    public AuthenticatorChallenge challenge(PlatformUser user) {
        PlatformUserAuthenticator authenticator = authenticators.findByPlatformUserId(user.getId())
                .filter(PlatformUserAuthenticator::isEnabled)
                .orElseThrow(() -> new IllegalStateException("No authenticator to challenge"));
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        authenticator.setTicketHash(Hashes.sha256Base64(ticket));
        authenticator.setTicketExpiresAt(clock.instant().plus(TICKET_TTL));
        authenticator.setTicketAttempts(0);
        authenticators.save(authenticator);
        return new AuthenticatorChallenge(ticket, TICKET_TTL.toSeconds());
    }

    /**
     * The account whose sign-in {@code ticket} finishes, once {@code code} is
     * the app's current code or an unused recovery code (spent). A wrong code
     * uses up one of the ticket's tries; the ticket is spent on success.
     */
    public Completed complete(String ticket, String code) {
        Instant now = clock.instant();
        PlatformUserAuthenticator authenticator = authenticators.findByTicketHash(Hashes.sha256Base64(ticket))
                .filter(a -> a.isEnabled() && a.getTicketExpiresAt() != null && a.getTicketExpiresAt().isAfter(now)
                        && a.getTicketAttempts() < MAX_ATTEMPTS)
                .orElseThrow(() -> new BadRequestException("This sign-in has ended; sign in again"));
        PlatformUser user = authenticator.getPlatformUser();
        OptionalLong step = match(authenticator, user, code);
        boolean recovery = false;
        if (step.isPresent()) {
            authenticator.setLastStep(step.getAsLong());
        } else if (spendRecoveryCode(authenticator, code)) {
            recovery = true;
        } else {
            authenticator.setTicketAttempts(authenticator.getTicketAttempts() + 1);
            authenticators.save(authenticator);
            throw new BadRequestException("The code is wrong");
        }
        authenticator.setTicketHash(null);
        authenticator.setTicketExpiresAt(null);
        authenticator.setTicketAttempts(0);
        authenticators.save(authenticator);
        return new Completed(user, recovery, hashes(authenticator).size());
    }

    /** A finished sign-in: whether a recovery code did it, and how many are left. */
    public record Completed(PlatformUser user, boolean usedRecoveryCode, int recoveryCodesLeft) {
    }

    // --- internals ----------------------------------------------------------

    private OptionalLong match(PlatformUserAuthenticator authenticator, PlatformUser user, String code) {
        byte[] secret;
        try {
            secret = Totp.fromBase32(cipher.decrypt(authenticator.getSecret(), associatedData(user)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("The authenticator secret cannot be opened", e);
        }
        return Totp.match(secret, code, clock.instant().getEpochSecond(), authenticator.getLastStep());
    }

    private List<String> newRecoveryCodes(PlatformUserAuthenticator authenticator) {
        List<String> codes = new ArrayList<>();
        List<String> hashes = new ArrayList<>();
        for (int i = 0; i < RECOVERY_CODES; i++) {
            byte[] bytes = new byte[7];
            random.nextBytes(bytes);
            String raw = Totp.base32(bytes).substring(0, 10).toLowerCase();
            codes.add(raw.substring(0, 5) + "-" + raw.substring(5));
            hashes.add(Hashes.sha256Base64(raw));
        }
        authenticator.setRecoveryCodeHashes(String.join(",", hashes));
        return codes;
    }

    private boolean spendRecoveryCode(PlatformUserAuthenticator authenticator, String code) {
        if (code == null) return false;
        String raw = code.replaceAll("[\\s-]", "").toLowerCase();
        if (raw.length() != 10) return false;
        String hash = Hashes.sha256Base64(raw);
        List<String> hashes = new ArrayList<>(hashes(authenticator));
        if (!hashes.remove(hash)) return false;
        authenticator.setRecoveryCodeHashes(String.join(",", hashes));
        return true;
    }

    private static List<String> hashes(PlatformUserAuthenticator authenticator) {
        String stored = authenticator.getRecoveryCodeHashes();
        return stored == null || stored.isBlank() ? List.of() : Arrays.asList(stored.split(","));
    }

    private static String associatedData(PlatformUser user) {
        return "platform-user-authenticator:" + user.getId();
    }
}

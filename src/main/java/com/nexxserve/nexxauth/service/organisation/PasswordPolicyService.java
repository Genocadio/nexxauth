package com.nexxserve.nexxauth.service.organisation;

import com.nexxserve.nexxauth.entity.OrganisationAuthConfig;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.exception.BadRequestException;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Component
public class PasswordPolicyService {

    private final BreachedPasswordChecker breachedPasswordChecker;

    public PasswordPolicyService(BreachedPasswordChecker breachedPasswordChecker) {
        this.breachedPasswordChecker = breachedPasswordChecker;
    }

    public void validate(OrganisationAuthConfig config, OrganisationUser user, String rawPassword) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new BadRequestException("Password is required");
        }
        int length = rawPassword.length();
        if (length < config.getPasswordMinLength() || length > config.getPasswordMaxLength()) {
            throw new BadRequestException("Password must be between " + config.getPasswordMinLength()
                    + " and " + config.getPasswordMaxLength() + " characters");
        }
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BadRequestException("Password must be at most 72 bytes (UTF-8)");
        }

        List<String> missing = new ArrayList<>();
        if (config.isPasswordRequireUppercase() && rawPassword.chars().noneMatch(Character::isUpperCase)) {
            missing.add("an uppercase letter");
        }
        if (config.isPasswordRequireLowercase() && rawPassword.chars().noneMatch(Character::isLowerCase)) {
            missing.add("a lowercase letter");
        }
        if (config.isPasswordRequireDigit() && rawPassword.chars().noneMatch(Character::isDigit)) {
            missing.add("a digit");
        }
        if (config.isPasswordRequireSymbol() && rawPassword.chars().allMatch(Character::isLetterOrDigit)) {
            missing.add("a symbol");
        }
        if (!missing.isEmpty()) {
            throw new BadRequestException("Password must contain " + String.join(", ", missing));
        }

        if (config.isPasswordDisallowIdentifier() && containsIdentifierFragment(user, rawPassword)) {
            throw new BadRequestException("Password must not contain your name, username, or email");
        }

        if (config.isPasswordBreachedCheckEnabled() && breachedPasswordChecker.isBreached(rawPassword)) {
            throw new BadRequestException("This password has appeared in a data breach. Choose a different password");
        }
    }

    private boolean containsIdentifierFragment(OrganisationUser user, String rawPassword) {
        String pwd = rawPassword.toLowerCase(Locale.ROOT);
        for (String candidate : identifierCandidates(user)) {
            String c = candidate.toLowerCase(Locale.ROOT).trim();
            if (c.length() >= 3 && pwd.contains(c)) return true;
        }
        return false;
    }

    private List<String> identifierCandidates(OrganisationUser user) {
        List<String> out = new ArrayList<>();
        if (user == null) return out;
        if (user.getUsername() != null) out.add(user.getUsername());
        if (user.getFirstName() != null) out.add(user.getFirstName());
        if (user.getLastName() != null) out.add(user.getLastName());
        String email = user.getPrimaryEmail();
        if (email != null) {
            out.add(email);
            int at = email.indexOf('@');
            if (at > 0) out.add(email.substring(0, at));
        }
        return out;
    }
}

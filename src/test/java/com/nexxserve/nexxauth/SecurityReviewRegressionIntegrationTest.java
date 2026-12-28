package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.repository.AccountLockoutRepository;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.security.lockout.AccountLockoutService;
import com.nexxserve.nexxauth.security.lockout.AccountLockoutStore;
import com.nexxserve.nexxauth.service.organisation.BreachedPasswordChecker;
import java.util.Base64;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.nexxserve.nexxauth.service.notify.NexxnotifyClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regression tests for the security review findings:
 * <ol>
 *   <li>an organisation id from another platform must never resolve under a
 *       platform slug the caller belongs to (cross-tenant access);</li>
 *   <li>failed OTP attempts must be persisted so {@code max-attempts}
 *       actually invalidates a code (they used to roll back with the request);</li>
 *   <li>the per-account lockout must not be bypassable by re-spelling the
 *       identifier or switching between username / email.</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class SecurityReviewRegressionIntegrationTest {

    /** Default app.verification.max-attempts. */
    private static final int MAX_ATTEMPTS = 5;
    /** AccountLockoutService.MAX_FAILURES. */
    private static final int LOCKOUT_THRESHOLD = 10;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganisationUserRepository userRepository;


    @MockitoBean
    private NexxnotifyClient nexxnotifyClient;

    @BeforeEach
    void resetMock() {
        clearInvocations(nexxnotifyClient);
        when(nexxnotifyClient.isConfigured()).thenReturn(true);
    }

    // ------------------------------------------------------------------
    // 1. Cross-platform organisation access
    // ------------------------------------------------------------------

    @Test
    void organisationOfAnotherPlatformIsNotFoundUnderOwnSlug() throws Exception {
        String bossA = registerPlatform("sr-iso-a@nexx.io", "sr-iso-a");
        String bossB = registerPlatform("sr-iso-b@nexx.io", "sr-iso-b");
        long orgOfA = createOrganisation(bossA, "/sr-iso-a", "Victim Org", "victim");

        // The owner still reaches it normally.
        mockMvc.perform(get("/sr-iso-a/organisations/" + orgOfA + "/users")
                        .header("Authorization", bearer(bossA)))
                .andExpect(status().isOk());

        // B's super user, using B's own slug (where the membership check
        // passes) plus A's organisation id: every route must answer 404.
        String foreign = "/sr-iso-b/organisations/" + orgOfA;
        mockMvc.perform(get(foreign).header("Authorization", bearer(bossB)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(foreign + "/users").header("Authorization", bearer(bossB)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post(foreign + "/users")
                        .header("Authorization", bearer(bossB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", "intruder", "password", "passw0rd1",
                                "firstName", "I", "lastName", "N"))))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(foreign + "/roles").header("Authorization", bearer(bossB)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(foreign + "/clients").header("Authorization", bearer(bossB)))
                .andExpect(status().isNotFound());
        mockMvc.perform(patch(foreign + "/auth-config")
                        .header("Authorization", bearer(bossB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("otpLoginEnabled", true))))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(foreign + "/session-settings").header("Authorization", bearer(bossB)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post(foreign + "/keys/rotate").header("Authorization", bearer(bossB)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(foreign + "/keys"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(foreign + "/docs/context"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/sr-iso-b/organisations/health/" + orgOfA)
                        .header("Authorization", bearer(bossB)))
                .andExpect(status().isNotFound());
    }

    @Test
    void orgUserCannotReadHealthOfAnotherOrganisation() throws Exception {
        String boss = registerPlatform("sr-health@nexx.io", "sr-health");
        long own = createOrganisation(boss, "/sr-health", "Own Org", "own");
        long other = createOrganisation(boss, "/sr-health", "Other Org", "other");
        String clientKey = createClient(boss, "/sr-health/organisations/" + own);
        registerOrgUser("/sr-health", own, clientKey, "healthuser", "health@example.com", "passw0rd1");
        String userToken = loginPassword("/sr-health", own, clientKey, "healthuser", "USERNAME", "passw0rd1");

        mockMvc.perform(get("/sr-health/organisations/health/" + own)
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/sr-health/organisations/health/" + other)
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------
    // 2. OTP attempt limit is persisted
    // ------------------------------------------------------------------

    @Test
    void loginOtpIsInvalidatedAfterMaxFailedAttempts() throws Exception {
        String boss = registerPlatform("sr-otp@nexx.io", "sr-otp");
        long orgId = createOrganisation(boss, "/sr-otp", "Otp Org", "otp");
        String clientKey = createClient(boss, "/sr-otp/organisations/" + orgId);
        enable("/sr-otp", orgId, boss, Map.of("otpLoginEnabled", true));
        enableEmailLogin(boss, "/sr-otp/organisations/" + orgId);
        registerOrgUser("/sr-otp", orgId, clientKey, "otpvictim", "otpvictim@example.com", "passw0rd1");

        String codeToken = objectMapper.readTree(mockMvc.perform(post("/sr-otp/auth/verifications/request")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "identifier", "otpvictim@example.com",
                                "channel", "EMAIL", "purpose", "LOGIN_OTP", "delivery", "OTP"))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("accessToken").asString();
        String code = capturedOtp();

        for (int i = 0; i < MAX_ATTEMPTS; i++) {
            otpLogin("/sr-otp", orgId, clientKey, "otpvictim@example.com", wrong(code), codeToken)
                    .andExpect(status().isUnauthorized());
        }
        // The right code no longer works: the attempts were persisted and the
        // token consumed, even though each failed request rolled back.
        otpLogin("/sr-otp", orgId, clientKey, "otpvictim@example.com", code, codeToken)
                .andExpect(status().isUnauthorized());
    }

    @Test
    void emailVerificationCodeIsInvalidatedAfterMaxFailedAttempts() throws Exception {
        String boss = registerPlatform("sr-ev@nexx.io", "sr-ev");
        long orgId = createOrganisation(boss, "/sr-ev", "Ev Org", "ev");
        String clientKey = createClient(boss, "/sr-ev/organisations/" + orgId);
        enable("/sr-ev", orgId, boss, Map.of("emailVerificationEnabled", true));
        registerOrgUser("/sr-ev", orgId, clientKey, "evuser", "evuser@example.com", "passw0rd1");
        clearInvocations(nexxnotifyClient);

        String codeToken = objectMapper.readTree(mockMvc.perform(post("/sr-ev/auth/verifications/request")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "identifier", "evuser@example.com",
                                "channel", "EMAIL", "purpose", "EMAIL_VERIFICATION", "delivery", "OTP"))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("accessToken").asString();
        String code = capturedOtp();

        for (int i = 0; i < MAX_ATTEMPTS; i++) {
            verifyEmail("/sr-ev", orgId, clientKey, "evuser@example.com", wrong(code), codeToken)
                    .andExpect(status().isBadRequest());
        }
        verifyEmail("/sr-ev", orgId, clientKey, "evuser@example.com", code, codeToken)
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------
    // 3. Lockout cannot be bypassed
    // ------------------------------------------------------------------

    @Test
    void lockoutAppliesAcrossCaseAndWhitespaceVariantsOfAnEmail() throws Exception {
        String boss = registerPlatform("sr-lock@nexx.io", "sr-lock");
        long orgId = createOrganisation(boss, "/sr-lock", "Lock Org", "lock");
        String clientKey = createClient(boss, "/sr-lock/organisations/" + orgId);
        enableEmailLogin(boss, "/sr-lock/organisations/" + orgId);
        registerOrgUser("/sr-lock", orgId, clientKey, "lockvictim", "lockvictim@example.com", "correctpass1");

        String[] variants = {"LockVictim@example.com", "lockvictim@EXAMPLE.com", " lockvictim@example.com",
                "LOCKVICTIM@EXAMPLE.COM", "lockVictim@Example.com"};
        for (int i = 0; i < LOCKOUT_THRESHOLD; i++) {
            passwordLogin("/sr-lock", orgId, clientKey, variants[i % variants.length], "EMAIL", "wrong" + i)
                    .andExpect(status().isUnauthorized());
        }
        // Locked: the correct password is refused under the canonical spelling.
        passwordLogin("/sr-lock", orgId, clientKey, "lockvictim@example.com", "EMAIL", "correctpass1")
                .andExpect(status().isUnauthorized());
    }

    @Test
    void lockoutAppliesAcrossUsernameAndEmailOfTheSameAccount() throws Exception {
        String boss = registerPlatform("sr-lock2@nexx.io", "sr-lock2");
        long orgId = createOrganisation(boss, "/sr-lock2", "Lock2 Org", "lock2");
        String clientKey = createClient(boss, "/sr-lock2/organisations/" + orgId);
        enableEmailLogin(boss, "/sr-lock2/organisations/" + orgId);
        registerOrgUser("/sr-lock2", orgId, clientKey, "multiid", "multiid@example.com", "correctpass1");

        // Half the budget through each identifier: neither identifier bucket
        // reaches the threshold on its own, the account bucket does.
        for (int i = 0; i < LOCKOUT_THRESHOLD / 2; i++) {
            passwordLogin("/sr-lock2", orgId, clientKey, "multiid", "USERNAME", "wrong" + i)
                    .andExpect(status().isUnauthorized());
            passwordLogin("/sr-lock2", orgId, clientKey, "multiid@example.com", "EMAIL", "wrong" + i)
                    .andExpect(status().isUnauthorized());
        }
        passwordLogin("/sr-lock2", orgId, clientKey, "multiid", "USERNAME", "correctpass1")
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------
    // 4. Action tokens cannot be turned into someone else's session
    // ------------------------------------------------------------------

    @Test
    void codeRequestTokenDoesNotAuthenticateAsTheAccount() throws Exception {
        Fixture f = otpOrg("sr-at1");
        registerOrgUser(f.platform, f.orgId, f.clientKey, "victim1", "victim1@example.com", "passw0rd1");

        // Anyone may ask for a login code for any address...
        String hint = requestLoginOtp(f, "victim1@example.com");
        // ...but the token they get back never stands for the account.
        mockMvc.perform(get(f.org + "/users/me").header("Authorization", bearer(hint)))
                .andExpect(status().isUnauthorized());
        assertThat(jwtPayload(hint).get("sub").asString()).isEqualTo("victim1@example.com");
    }

    @Test
    void ownCodePlusVictimTokenDoesNotSignInAsVictim() throws Exception {
        Fixture f = otpOrg("sr-at2");
        registerOrgUser(f.platform, f.orgId, f.clientKey, "victim2", "victim2@example.com", "passw0rd1");
        // The attacker holds an account of their own in the same organisation.
        registerOrgUser(f.platform, f.orgId, f.clientKey, "attacker2", "attacker@evil.test", "passw0rd1");
        String victimHint = requestLoginOtp(f, "victim2@example.com");
        clearInvocations(nexxnotifyClient);
        String attackerToken = requestLoginOtp(f, "attacker@evil.test");
        String attackerCode = capturedOtp();

        // The attacker's own code with the victim's token signs nobody in: a
        // code is only taken with the token returned when it was asked for.
        mockMvc.perform(post(f.platform + "/auth/login")
                        .header("X-Client-Id", f.clientKey)
                        .header("Authorization", bearer(victimHint))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", f.orgId, "identifier", "attacker@evil.test",
                                "identifierType", "EMAIL", "authType", "OTP", "otpCode", attackerCode))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.accessToken").doesNotExist());
        // With its own token, it signs the attacker in to their own account.
        MvcResult login = mockMvc.perform(post(f.platform + "/auth/login")
                        .header("X-Client-Id", f.clientKey)
                        .header("Authorization", bearer(attackerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", f.orgId, "identifier", "attacker@evil.test",
                                "identifierType", "EMAIL", "authType", "OTP", "otpCode", attackerCode))))
                .andExpect(status().isOk())
                .andReturn();
        String access = objectMapper.readTree(login.getResponse().getContentAsString()).get("accessToken").asString();
        mockMvc.perform(get(f.org + "/users/me").header("Authorization", bearer(access)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("attacker@evil.test"));
    }

    @Test
    void verifyingAnAddressCodeAloneIssuesNoSession() throws Exception {
        Fixture f = otpOrg("sr-at3");
        enable(f.platform, f.orgId, f.boss, Map.of("emailVerificationEnabled", true));
        registerOrgUser(f.platform, f.orgId, f.clientKey, "verif3", "verif3@example.com", "passw0rd1");
        clearInvocations(nexxnotifyClient);
        MvcResult req = mockMvc.perform(post(f.platform + "/auth/verifications/request")
                        .header("X-Client-Id", f.clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", f.orgId, "identifier", "verif3@example.com",
                                "channel", "EMAIL", "purpose", "EMAIL_VERIFICATION", "delivery", "OTP"))))
                .andExpect(status().isOk())
                .andReturn();
        String hint = objectMapper.readTree(req.getResponse().getContentAsString()).get("accessToken").asString();
        String code = capturedOtp();

        // The address gets verified, but holding the inbox is not the account.
        mockMvc.perform(post(f.platform + "/auth/verifications/verify")
                        .header("X-Client-Id", f.clientKey)
                        .header("Authorization", bearer(hint))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", f.orgId, "identifier", "verif3@example.com",
                                "purpose", "EMAIL_VERIFICATION", "code", code))))
                .andExpect(status().isNoContent());
    }

    @Test
    void otpSignInIsRefusedForAChannelThatCannotSignIn() throws Exception {
        String boss = registerPlatform("sr-at4@nexx.io", "sr-at4");
        long orgId = createOrganisation(boss, "/sr-at4", "At4 Org", "at4");
        String clientKey = createClient(boss, "/sr-at4/organisations/" + orgId);
        // OTP sign-in on, but email is not a sign-in identifier (the default).
        enable("/sr-at4", orgId, boss, Map.of("otpLoginEnabled", true));
        registerOrgUser("/sr-at4", orgId, clientKey, "at4user", "at4@example.com", "passw0rd1");

        mockMvc.perform(post("/sr-at4/auth/verifications/request")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "identifier", "at4@example.com",
                                "channel", "EMAIL", "purpose", "LOGIN_OTP", "delivery", "OTP"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void accessTokenNamesItsOrganisationAsAudience() throws Exception {
        Fixture f = otpOrg("sr-at5");
        registerOrgUser(f.platform, f.orgId, f.clientKey, "aud5", "aud5@example.com", "passw0rd1");
        String token = loginPassword(f.platform, f.orgId, f.clientKey, "aud5", "USERNAME", "passw0rd1");
        var payload = jwtPayload(token);
        var aud = payload.get("aud");
        String audience = aud.isArray() ? aud.get(0).asString() : aud.asString();
        assertThat(audience).isEqualTo("org:" + f.orgId);
    }

    // ------------------------------------------------------------------
    // 5. Persistent lockout, phones, secure defaults
    // ------------------------------------------------------------------

    @Autowired
    private AccountLockoutStore lockoutStore;

    @Autowired
    private AccountLockoutRepository lockoutRepository;

    @MockitoBean
    private BreachedPasswordChecker breachedPasswordChecker;

    @Test
    void lockoutIsSharedByEveryInstanceThroughTheDatabase() throws Exception {
        String boss = registerPlatform("sr-persist@nexx.io", "sr-persist");
        long orgId = createOrganisation(boss, "/sr-persist", "Persist Org", "persist");
        String clientKey = createClient(boss, "/sr-persist/organisations/" + orgId);
        registerOrgUser("/sr-persist", orgId, clientKey, "persisted", "persisted@example.com", "correctpass1");
        for (int i = 0; i < LOCKOUT_THRESHOLD; i++) {
            passwordLogin("/sr-persist", orgId, clientKey, "persisted", "USERNAME", "wrong" + i)
                    .andExpect(status().isUnauthorized());
        }
        // A second instance (fresh service, no shared memory) sees the lock,
        // which also means it survives a restart.
        var otherInstance = new AccountLockoutService(lockoutStore, lockoutRepository);
        assertThat(otherInstance.isLocked(orgId, "PERSISTED")).isTrue();
        assertThat(otherInstance.remainingLockoutSeconds(orgId, "persisted")).isPositive();
    }

    @Test
    void phonesMustBeInternationalAndAreStoredAsE164() throws Exception {
        String boss = registerPlatform("sr-phone@nexx.io", "sr-phone");
        long orgId = createOrganisation(boss, "/sr-phone", "Phone Org", "phone");
        String org = "/sr-phone/organisations/" + orgId;
        String clientKey = createClient(boss, org);
        mockMvc.perform(patch(org).header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("phoneCanLogin", true))))
                .andExpect(status().isOk());

        // No country code: refused (no default country is assumed).
        mockMvc.perform(post("/sr-phone/auth/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "username", "local", "phone", "0788123456",
                                "password", "passw0rd1", "firstName", "F", "lastName", "L"))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/sr-phone/auth/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "username", "intl",
                                "phone", "+250 788 123 456",
                                "password", "passw0rd1", "firstName", "F", "lastName", "L"))))
                .andExpect(status().isCreated());
        // Another spelling of the same number is the same account.
        passwordLogin("/sr-phone", orgId, clientKey, "00250-788-123-456", "PHONE", "passw0rd1")
                .andExpect(status().isOk());
        // ...and cannot be registered twice.
        mockMvc.perform(post("/sr-phone/auth/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "username", "dupe",
                                "phone", "+250788123456",
                                "password", "passw0rd1", "firstName", "F", "lastName", "L"))))
                .andExpect(status().isConflict());
    }

    @Test
    void newOrganisationsDefaultToEmailVerificationAndBreachedCheck() throws Exception {
        String boss = registerPlatform("sr-defaults@nexx.io", "sr-defaults");
        long orgId = createOrganisation(boss, "/sr-defaults", "Defaults Org", "defaults");
        mockMvc.perform(get("/sr-defaults/organisations/" + orgId + "/auth-config")
                        .header("Authorization", bearer(boss)))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.emailVerificationEnabled").value(true))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.passwordBreachedCheckEnabled").value(true))
                // Optional, not mandatory: users are asked, not blocked.
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.requireEmailVerificationOnRegister").value(false));
    }

    @Test
    void breachedPasswordIsRefusedByDefault() throws Exception {
        String boss = registerPlatform("sr-breach@nexx.io", "sr-breach");
        long orgId = createOrganisation(boss, "/sr-breach", "Breach Org", "breach");
        String clientKey = createClient(boss, "/sr-breach/organisations/" + orgId);
        when(breachedPasswordChecker.isBreached(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
        try {
            mockMvc.perform(post("/sr-breach/auth/register")
                            .header("X-Client-Id", clientKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("organisationId", orgId, "username", "pwned",
                                    "password", "password123", "firstName", "F", "lastName", "L"))))
                    .andExpect(status().isBadRequest());
        } finally {
            org.mockito.Mockito.reset(breachedPasswordChecker);
        }
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    @Test
    void usernameIsLettersDigitsDashAndUnderscoreOnly() throws Exception {
        String boss = registerPlatform("sr-uname@nexx.io", "sr-uname");
        long orgId = createOrganisation(boss, "/sr-uname", "Uname Org", "uname");
        String clientKey = createClient(boss, "/sr-uname/organisations/" + orgId);
        for (String taken : new String[]{"alice@example.com", "+250788123456", "00250788123456",
                "john doe", "john.doe", "jöhn", "a/b"}) {
            registerWithUsername("/sr-uname", orgId, clientKey, taken).andExpect(status().isBadRequest());
        }
        // Digit-only and 00-prefixed names that are not phone numbers stay usernames.
        registerWithUsername("/sr-uname", orgId, clientKey, "20230145").andExpect(status().isCreated());
        registerWithUsername("/sr-uname", orgId, clientKey, "007bond").andExpect(status().isCreated());
        registerWithUsername("/sr-uname", orgId, clientKey, "Jane_Doe-2").andExpect(status().isCreated());
    }

    @Test
    void untypedEmailOrPhoneSignInFindsTheRealOwnerNotAUsernameSpelledTheSame() throws Exception {
        String boss = registerPlatform("sr-shadow@nexx.io", "sr-shadow");
        long orgId = createOrganisation(boss, "/sr-shadow", "Shadow Org", "shadow");
        String org = "/sr-shadow/organisations/" + orgId;
        String clientKey = createClient(boss, org);
        mockMvc.perform(patch(org).header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("emailCanLogin", true, "phoneCanLogin", true))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/sr-shadow/auth/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "username", "alice",
                                "email", "alice@example.com", "phone", "+250788123456",
                                "password", "alice-pass-1", "firstName", "A", "lastName", "A"))))
                .andExpect(status().isCreated());
        // Accounts made before usernames were restricted may still hold such names.
        registerWithUsername("/sr-shadow", orgId, clientKey, "mallory").andExpect(status().isCreated());
        registerWithUsername("/sr-shadow", orgId, clientKey, "mallory2").andExpect(status().isCreated());
        renameUser(orgId, "mallory", "alice@example.com");
        renameUser(orgId, "mallory2", "+250788123456");

        Long alice = userRepository.findByOrganisationIdAndUsername(orgId, "alice").orElseThrow().getId();
        for (String identifier : new String[]{"alice@example.com", "+250 788 123 456"}) {
            MvcResult result = mockMvc.perform(post("/sr-shadow/auth/login")
                            .header("X-Client-Id", clientKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("identifier", identifier, "password", "alice-pass-1"))))
                    .andExpect(status().isOk())
                    .andReturn();
            String token = objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asString();
            assertThat(jwtPayload(token).get("sub").asString()).isEqualTo(String.valueOf(alice));
        }
    }

    private org.springframework.test.web.servlet.ResultActions registerWithUsername(String platform, long orgId,
                                                                                    String clientKey,
                                                                                    String username) throws Exception {
        return mockMvc.perform(post(platform + "/auth/register")
                .header("X-Client-Id", clientKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("organisationId", orgId, "username", username,
                        "password", "some-pass-1", "firstName", "F", "lastName", "L"))));
    }

    private void renameUser(long orgId, String from, String to) {
        var user = userRepository.findByOrganisationIdAndUsername(orgId, from).orElseThrow();
        user.setUsername(to);
        userRepository.save(user);
    }

    private record Fixture(String platform, long orgId, String org, String clientKey, String boss) {
    }

    /** A platform + org with OTP sign-in by email enabled and a WEB client. */
    private Fixture otpOrg(String slug) throws Exception {
        String boss = registerPlatform(slug + "@nexx.io", slug);
        String platform = "/" + slug;
        long orgId = createOrganisation(boss, platform, "Org " + slug, "org");
        String org = platform + "/organisations/" + orgId;
        String clientKey = createClient(boss, org);
        enable(platform, orgId, boss, Map.of("otpLoginEnabled", true));
        enableEmailLogin(boss, org);
        return new Fixture(platform, orgId, org, clientKey, boss);
    }

    private String requestLoginOtp(Fixture f, String email) throws Exception {
        MvcResult result = mockMvc.perform(post(f.platform + "/auth/verifications/request")
                        .header("X-Client-Id", f.clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", f.orgId, "identifier", email,
                                "channel", "EMAIL", "purpose", "LOGIN_OTP", "delivery", "OTP"))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asString();
    }

    private tools.jackson.databind.JsonNode jwtPayload(String jwt) {
        String payload = jwt.split("\\.")[1];
        return objectMapper.readTree(Base64.getUrlDecoder().decode(payload));
    }

    private static String wrong(String code) {
        // Same length, different value.
        char last = code.charAt(code.length() - 1);
        return code.substring(0, code.length() - 1) + (last == '0' ? '1' : '0');
    }

    private org.springframework.test.web.servlet.ResultActions otpLogin(String platform, long orgId, String clientKey,
                                                                        String identifier, String code,
                                                                        String verificationToken) throws Exception {
        return mockMvc.perform(post(platform + "/auth/login")
                .header("X-Client-Id", clientKey)
                .header("Authorization", "Bearer " + verificationToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("organisationId", orgId, "identifier", identifier,
                        "identifierType", "EMAIL", "authType", "OTP", "otpCode", code))));
    }

    private org.springframework.test.web.servlet.ResultActions verifyEmail(String platform, long orgId, String clientKey,
                                                                           String identifier, String code,
                                                                           String verificationToken) throws Exception {
        return mockMvc.perform(post(platform + "/auth/verifications/verify")
                .header("X-Client-Id", clientKey)
                .header("Authorization", "Bearer " + verificationToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("organisationId", orgId, "identifier", identifier,
                        "purpose", "EMAIL_VERIFICATION", "code", code))));
    }

    private org.springframework.test.web.servlet.ResultActions passwordLogin(String platform, long orgId, String clientKey,
                                                                             String identifier, String identifierType,
                                                                             String password) throws Exception {
        return mockMvc.perform(post(platform + "/auth/login")
                .header("X-Client-Id", clientKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("organisationId", orgId, "identifier", identifier,
                        "identifierType", identifierType, "password", password))));
    }

    private String loginPassword(String platform, long orgId, String clientKey, String identifier,
                                 String identifierType, String password) throws Exception {
        MvcResult result = passwordLogin(platform, orgId, clientKey, identifier, identifierType, password)
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asString();
    }

    private void registerOrgUser(String platform, long orgId, String clientKey, String username, String email,
                                 String password) throws Exception {
        mockMvc.perform(post(platform + "/auth/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "username", username, "email", email,
                                "password", password, "firstName", "F", "lastName", "L"))))
                .andExpect(status().isCreated());
    }

    private void enableEmailLogin(String boss, String org) throws Exception {
        mockMvc.perform(patch(org)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("emailCanLogin", true))))
                .andExpect(status().isOk());
    }

    private void enable(String platform, long orgId, String boss, Map<String, Object> flags) throws Exception {
        mockMvc.perform(patch(platform + "/organisations/" + orgId + "/auth-config")
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(flags)))
                .andExpect(status().isOk());
    }

    @SuppressWarnings("unchecked")
    private String capturedOtp() {
        ArgumentCaptor<Map<String, Object>> variables = ArgumentCaptor.forClass(Map.class);
        verify(nexxnotifyClient).sendForOrganisation(any(), eq(VerificationDelivery.OTP),
                any(VerificationChannel.class), anyString(), variables.capture());
        return (String) variables.getValue().get("code");
    }

    private String createClient(String boss, String org) throws Exception {
        MvcResult result = mockMvc.perform(post(org + "/clients")
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Test Client", "type", "WEB"))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("clientKey").asString();
    }

    private String registerPlatform(String email, String slug) throws Exception {
        MvcResult result = PlatformSignup.register(mockMvc, objectMapper, Map.of("firstName", "F", "lastName", "L", "email", email,
                                "password", "password1", "platformName", "Review " + slug,
                                "platformSlug", slug))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asString();
    }

    private long createOrganisation(String boss, String platform, String name, String slug) throws Exception {
        MvcResult result = mockMvc.perform(post(platform + "/organisations")
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", name, "slug", slug))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }
}

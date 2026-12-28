package com.nexxserve.nexxauth;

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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Server-sent login challenges: 2FA after password, verify-at-next-login
 * flags set by an admin, register-required verification gating, and the
 * organisation-wide verification-mode default. The OTP/link values are
 * captured from the mocked {@link NexxnotifyClient} and replayed as the code
 * or link the "user" receives.
 */
@SpringBootTest
@AutoConfigureMockMvc
class OrganisationLoginChallengeIntegrationTest {

    private static final String[] SLUGS = {"c1", "c2", "c3", "c4", "c5", "c6", "c7", "c8", "c9"};

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private NexxnotifyClient nexxnotifyClient;

    /** Every channel sends (a mock's forOrganisation answers an empty map: no blocks). */
    @MockitoBean
    private com.nexxserve.nexxauth.service.notify.NotifyChannelAvailability channelAvailability;

    @BeforeEach
    void resetMock() {
        clearInvocations(nexxnotifyClient);
        // The login-challenge flows deliver OTPs through the notification
        // service; the tests exercise the happy path, so the mock is treated
        // as configured.
        when(nexxnotifyClient.isConfigured()).thenReturn(true);
    }

    @Test
    void twoFactorPasswordLoginSendsChallengeThenTradesCodeForSession() throws Exception {
        String platform = "/" + SLUGS[0];
        String boss = registerPlatform("ch2fa-boss@nexx.io", SLUGS[0]);
        long orgId = createOrganisation(boss, platform, "TwoFactor Org", "twofactor-org");
        String org = platform + "/organisations/" + orgId;
        String orgAuth = platform + "/auth";
        String clientKey = createClient(boss, org, "Test Client");
        enable(platform, orgId, boss, Map.of("twoFactorEnabled", true,
                "emailVerificationEnabled", false));

        registerUser(orgAuth, clientKey, orgId, "ch2fa", "ch2fa@example.com", "passw0rd1");

        // password alone is no longer enough: the server sends an OTP and the
        // response carries an action token and OTP_NEEDED action
        MvcResult login = mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "identifier", "ch2fa",
                                "identifierType", "USERNAME",
                                "password", "passw0rd1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actionToken").isNotEmpty())
                .andExpect(jsonPath("$.status").value("ACTION_REQUIRED"))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(jsonPath("$.expiresInSeconds").value(300))
                .andExpect(jsonPath("$.actions[0]").value("OTP_NEEDED"))
                .andReturn();

        String actionToken = objectMapper.readTree(login.getResponse().getContentAsString())
                .get("actionToken").asString();
        String code = capturedCode();

        // solving via VERIFY mode with action token bearer issues the full session
        MvcResult solved = mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .header("Authorization", bearer(actionToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("mode", "VERIFY", "verificationCode", code))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.actions.length()").value(0))
                .andExpect(jsonPath("$.user.username").value("ch2fa"))
                .andReturn();

        String token = objectMapper.readTree(solved.getResponse().getContentAsString()).get("accessToken").asString();
        mockMvc.perform(get(org + "/users/me").header("Authorization", bearer(token)))
                .andExpect(status().isOk());
    }

    @Test
    void wrongCodeOnTwoFactorKeepsChallengeOpenAndThenSucceeds() throws Exception {
        String platform = "/" + SLUGS[4];
        String boss = registerPlatform("ch2fa-wrong-boss@nexx.io", SLUGS[4]);
        long orgId = createOrganisation(boss, platform, "Wrong 2fa Org", "wrong2fa-org");
        String org = platform + "/organisations/" + orgId;
        String orgAuth = platform + "/auth";
        String clientKey = createClient(boss, org, "Test Client");
        enable(platform, orgId, boss, Map.of("twoFactorEnabled", true,
                "emailVerificationEnabled", false));

        registerUser(orgAuth, clientKey, orgId, "ch2fa2", "ch2fa2@example.com", "passw0rd1");

        MvcResult login = mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "identifier", "ch2fa2",
                                "identifierType", "USERNAME",
                                "password", "passw0rd1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTION_REQUIRED"))
                .andExpect(jsonPath("$.actionToken").isNotEmpty())
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.tokenType").doesNotExist())
                .andExpect(jsonPath("$.actions[0]").value("OTP_NEEDED"))
                .andReturn();
        String actionToken = objectMapper.readTree(login.getResponse().getContentAsString())
                .get("actionToken").asString();
        String code = capturedCode();
        clearInvocations(nexxnotifyClient);

        // a wrong code is rejected...
        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .header("Authorization", bearer(actionToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("mode", "VERIFY", "verificationCode", "000000"))))
                .andExpect(status().isUnauthorized());

        // ...the right code still completes the login
        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .header("Authorization", bearer(actionToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("mode", "VERIFY", "verificationCode", code))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.actions.length()").value(0));
    }

    @Test
    void adminSetVerifyAtNextLoginBlocksPasswordLoginUntilEmailProven() throws Exception {
        String platform = "/" + SLUGS[1];
        String boss = registerPlatform("ch-next-boss@nexx.io", SLUGS[1]);
        long orgId = createOrganisation(boss, platform, "NextLogin Org", "nextlogin-org");
        String org = platform + "/organisations/" + orgId;
        String orgAuth = platform + "/auth";
        String clientKey = createClient(boss, org, "Test Client");

        MvcResult reg = mockMvc.perform(post(orgAuth + "/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "organisationId", orgId, "username", "chnext",
                                "email", "chnext@example.com", "password", "passw0rd1",
                                "firstName", "C", "lastName", "N"))))
                .andExpect(status().isCreated())
                .andReturn();
        long userId = objectMapper.readTree(reg.getResponse().getContentAsString())
                .get("user").get("id").asLong();

        // admin forces email verification at next login
        mockMvc.perform(patch(org + "/users/" + userId)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("requireEmailVerificationAtNextLogin", true))))
                .andExpect(status().isOk());

        MvcResult login = mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "identifier", "chnext",
                                "identifierType", "USERNAME",
                                "password", "passw0rd1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actionToken").isNotEmpty())
                .andExpect(jsonPath("$.status").value("ACTION_REQUIRED"))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(jsonPath("$.actions[0]").value("VERIFY_EMAIL"))
                .andReturn();

        String actionToken = objectMapper.readTree(login.getResponse().getContentAsString())
                .get("actionToken").asString();
        String code = capturedCode();

        MvcResult solved = mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .header("Authorization", bearer(actionToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("mode", "VERIFY", "verificationCode", code))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.user.emailVerified").value(true))
                .andReturn();
        String token = objectMapper.readTree(solved.getResponse().getContentAsString()).get("accessToken").asString();

        // a subsequent login is a plain password login again (flag consumed)
        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "identifier", "chnext",
                                "identifierType", "USERNAME",
                                "password", "passw0rd1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.actions.length()").value(0));

        mockMvc.perform(get(org + "/users/me").header("Authorization", bearer(token)))
                .andExpect(status().isOk());
    }

    @Test
    void registerRequiredVerificationGatesSessionUntilEmailVerified() throws Exception {
        String platform = "/" + SLUGS[2];
        String boss = registerPlatform("ch-gate-boss@nexx.io", SLUGS[2]);
        long orgId = createOrganisation(boss, platform, "GateVerification Org", "gateverification-org");
        String org = platform + "/organisations/" + orgId;
        String orgAuth = platform + "/auth";
        String clientKey = createClient(boss, org, "Test Client");
        enable(platform, orgId, boss, Map.of(
                "requireEmailVerificationOnRegister", true,
                "verificationMode", "OTP"));

        // the org demands verification: the code is sent at registration and
        // the session is gated (no refresh token) until the email is proven
        mockMvc.perform(post(orgAuth + "/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "organisationId", orgId, "username", "chgate",
                                "email", "chgate@example.com", "password", "passw0rd1",
                                "firstName", "C", "lastName", "G"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.actionToken").isNotEmpty())
                .andExpect(jsonPath("$.status").value("ACTION_REQUIRED"))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(jsonPath("$.user.emailVerified").value(false))
                .andExpect(jsonPath("$.actions[0]").value("VERIFY_EMAIL"));

        String code = capturedCode();
        mockMvc.perform(post(orgAuth + "/verifications/verify")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "organisationId", orgId, "identifier", "chgate@example.com",
                                "purpose", "EMAIL_VERIFICATION", "code", code))))
                .andExpect(status().isNoContent());

        // the next login is fully allowed
        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "identifier", "chgate",
                                "identifierType", "USERNAME",
                                "password", "passw0rd1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.user.emailVerified").value(true))
                .andExpect(jsonPath("$.actions").isEmpty());
    }

    @Test
    void twoFactorLoginIsLockedWhenNotifierNotConfigured() throws Exception {
        // Without a notification service the 2FA code cannot be sent, so the
        // login is rejected with a clear error instead of a send failure.
        when(nexxnotifyClient.isConfigured()).thenReturn(false);
        String platform = "/" + SLUGS[5];
        String boss = registerPlatform("ch-lock-boss@nexx.io", SLUGS[5]);
        long orgId = createOrganisation(boss, platform, "Locked 2fa Org", "locked2fa-org");
        String org = platform + "/organisations/" + orgId;
        String orgAuth = platform + "/auth";
        String clientKey = createClient(boss, org, "Test Client");
        enable(platform, orgId, boss, Map.of("twoFactorEnabled", true));
        registerUser(orgAuth, clientKey, orgId, "chlock", "chlock@example.com", "passw0rd1");

        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "identifier", "chlock",
                                "identifierType", "USERNAME",
                                "password", "passw0rd1"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void verificationModeDefaultDrivesDeliveryAndRequestCanOverride() throws Exception {
        String platform = "/" + SLUGS[3];
        String boss = registerPlatform("ch-mode-boss@nexx.io", SLUGS[3]);
        long orgId = createOrganisation(boss, platform, "Mode Org", "mode-org");
        String org = platform + "/organisations/" + orgId;
        String orgAuth = platform + "/auth";
        String clientKey = createClient(boss, org, "Test Client");
        enable(platform, orgId, boss, Map.of(
                "emailVerificationEnabled", true,
                "verificationMode", "LINK"));

        registerUser(orgAuth, clientKey, orgId, "chmode", "mode@example.com", "passw0rd1");

        // no delivery on the request: the org's LINK mode applies
        mockMvc.perform(post(orgAuth + "/verifications/request")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "organisationId", orgId, "identifier", "mode@example.com",
                                "channel", "EMAIL", "purpose", "EMAIL_VERIFICATION"))))
                .andExpect(status().isOk());

        String link = capturedLink();
        mockMvc.perform(get(platform + "/auth/verifications/complete?token=" + extractToken(link)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true));

        // an explicit delivery on the request still overrides the org default
        clearInvocations(nexxnotifyClient);
        mockMvc.perform(post(orgAuth + "/verifications/request")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "organisationId", orgId, "identifier", "mode@example.com",
                                "channel", "EMAIL", "purpose", "EMAIL_VERIFICATION", "delivery", "OTP"))))
                .andExpect(status().isOk());
        capturedCode();
    }

    @Test
    void optionalEmailVerificationIssuesNormalSessionWithActionForExistingAndNewAccounts() throws Exception {
        String platform = "/" + SLUGS[6];
        String boss = registerPlatform("ch-opt-boss@nexx.io", SLUGS[6]);
        long orgId = createOrganisation(boss, platform, "Optional Verify Org", "optverify-org");
        String org = platform + "/organisations/" + orgId;
        String orgAuth = platform + "/auth";
        String clientKey = createClient(boss, org, "Test Client");

        // Existing user created before emailVerificationEnabled is turned on
        registerUser(orgAuth, clientKey, orgId, "existinguser", "existing@example.com", "passw0rd1");

        // Enable email verification as optional (default: enforceEmailVerificationForExistingUsers = false)
        enable(platform, orgId, boss, Map.of("emailVerificationEnabled", true));

        // Existing user logs in: receives normal access + refresh token and VERIFY_EMAIL action
        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "identifier", "existinguser",
                                "identifierType", "USERNAME", "password", "passw0rd1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.actions[0]").value("VERIFY_EMAIL"));

        // New user registers when requireEmailVerificationOnRegister is false: receives normal access + refresh token and VERIFY_EMAIL action
        mockMvc.perform(post(orgAuth + "/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "organisationId", orgId, "username", "newuser",
                                "email", "new@example.com", "password", "passw0rd1",
                                "firstName", "N", "lastName", "U"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.actions[0]").value("VERIFY_EMAIL"));
    }

    @Test
    void enforceEmailVerificationForExistingUsersRequiresShortActionTokenUntilVerified() throws Exception {
        String platform = "/" + SLUGS[7];
        String boss = registerPlatform("ch-enf-boss@nexx.io", SLUGS[7]);
        long orgId = createOrganisation(boss, platform, "Enforce Verify Org", "enfverify-org");
        String org = platform + "/organisations/" + orgId;
        String orgAuth = platform + "/auth";
        String clientKey = createClient(boss, org, "Test Client");

        registerUser(orgAuth, clientKey, orgId, "enfuser", "enf@example.com", "passw0rd1");

        // Enable email verification and enforce for existing unverified accounts
        enable(platform, orgId, boss, Map.of(
                "emailVerificationEnabled", true,
                "enforceEmailVerificationForExistingUsers", true));

        // Existing user logs in: receives short 5m action token, no refresh token, and VERIFY_EMAIL action
        MvcResult login = mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "identifier", "enfuser",
                                "identifierType", "USERNAME", "password", "passw0rd1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actionToken").isNotEmpty())
                .andExpect(jsonPath("$.status").value("ACTION_REQUIRED"))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(jsonPath("$.expiresInSeconds").value(300))
                .andExpect(jsonPath("$.actions[0]").value("VERIFY_EMAIL"))
                .andReturn();

        String actionToken = objectMapper.readTree(login.getResponse().getContentAsString())
                .get("actionToken").asString();
        String code = capturedCode();

        // Completing verification grants normal tokens
        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .header("Authorization", bearer(actionToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("mode", "VERIFY", "verificationCode", code))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.user.emailVerified").value(true))
                .andExpect(jsonPath("$.actions").isEmpty());
    }

    @Test
    void enablingRequireEmailVerificationOnRegisterDoesNotGateExistingAccountsAndVerifyWithActionTokenIssuesSession() throws Exception {
        String platform = "/" + SLUGS[8];
        String boss = registerPlatform("ch-regonly-boss@nexx.io", SLUGS[8]);
        long orgId = createOrganisation(boss, platform, "RegOnly Org", "regonly-org");
        String org = platform + "/organisations/" + orgId;
        String orgAuth = platform + "/auth";
        String clientKey = createClient(boss, org, "Test Client");

        // 1. Existing user registers before requireEmailVerificationOnRegister is enabled
        registerUser(orgAuth, clientKey, orgId, "olduser", "old@example.com", "passw0rd1");

        // 2. Admin enables requireEmailVerificationOnRegister (without enforceEmailVerificationForExistingUsers)
        enable(platform, orgId, boss, Map.of("requireEmailVerificationOnRegister", true));

        // 3. Existing user logs in: STILL gets normal access + refresh token and VERIFY_EMAIL action (not gated!)
        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "identifier", "olduser",
                                "identifierType", "USERNAME", "password", "passw0rd1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.actions[0]").value("VERIFY_EMAIL"));

        // 4. New user registers: IS gated (short actionToken, no refreshToken)
        MvcResult newReg = mockMvc.perform(post(orgAuth + "/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "organisationId", orgId, "username", "gatednew",
                                "email", "gatednew@example.com", "password", "passw0rd1",
                                "firstName", "G", "lastName", "N"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.actionToken").isNotEmpty())
                .andExpect(jsonPath("$.status").value("ACTION_REQUIRED"))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(jsonPath("$.actions[0]").value("VERIFY_EMAIL"))
                .andReturn();

        String regActionToken = objectMapper.readTree(newReg.getResponse().getContentAsString())
                .get("actionToken").asString();
        String code = capturedCode();

        // 4a. While gated by VERIFY_EMAIL, the action token can read /users/me to inspect profile/addresses,
        // but cannot reach general org endpoints like /users
        mockMvc.perform(get(org + "/users/me")
                        .header("Authorization", bearer(regActionToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("gatednew@example.com"));
        mockMvc.perform(get(org + "/users")
                        .header("Authorization", bearer(regActionToken)))
                .andExpect(status().isUnauthorized());

        // 5. Verifying via /auth/verifications/verify with the action token in Authorization immediately returns full session tokens (200 OK)
        mockMvc.perform(post(orgAuth + "/verifications/verify")
                        .header("X-Client-Id", clientKey)
                        .header("Authorization", bearer(regActionToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "organisationId", orgId, "purpose", "EMAIL_VERIFICATION", "code", code))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.user.emailVerified").value(true))
                .andExpect(jsonPath("$.actions").isEmpty());
    }

    // --- helpers ---

    private void registerUser(String orgAuth, String clientKey, long orgId,
                              String username, String email, String password) throws Exception {
        mockMvc.perform(post(orgAuth + "/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "organisationId", orgId, "username", username,
                                "email", email, "password", password,
                                "firstName", "C", "lastName", "U"))))
                .andExpect(status().isCreated());
    }

    private void enable(String platform, long orgId, String boss, Map<String, Object> flags) throws Exception {
        mockMvc.perform(patch(platform + "/organisations/" + orgId + "/auth-config")
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(flags)))
                .andExpect(status().isOk());
    }

    @SuppressWarnings("unchecked")
    private String capturedCode() {
        ArgumentCaptor<Map<String, Object>> variables = ArgumentCaptor.forClass(Map.class);
        verify(nexxnotifyClient).sendForOrganisation(any(), org.mockito.ArgumentMatchers.eq(VerificationDelivery.OTP),
                org.mockito.ArgumentMatchers.any(VerificationChannel.class),
                org.mockito.ArgumentMatchers.anyString(), variables.capture());
        return (String) variables.getValue().get("code");
    }

    @SuppressWarnings("unchecked")
    private String capturedLink() {
        ArgumentCaptor<Map<String, Object>> variables = ArgumentCaptor.forClass(Map.class);
        verify(nexxnotifyClient).sendForOrganisation(any(), org.mockito.ArgumentMatchers.eq(VerificationDelivery.LINK),
                org.mockito.ArgumentMatchers.any(VerificationChannel.class),
                org.mockito.ArgumentMatchers.anyString(), variables.capture());
        return (String) variables.getValue().get("link");
    }

    private String extractToken(String link) {
        return link.substring(link.indexOf("token=") + "token=".length());
    }

    private String createClient(String boss, String org, String name) throws Exception {
        MvcResult result = mockMvc.perform(post(org + "/clients")
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", name, "type", "WEB"))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("clientKey").asString();
    }

    private String registerPlatform(String email, String slug) throws Exception {
        MvcResult result = PlatformSignup.register(mockMvc, objectMapper, Map.of(
                                "firstName", "F", "lastName", "L",
                                "email", email, "password", "password1",
                                "platformName", "Challenge Platform", "platformSlug", slug))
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

    private String bearer(String token) {
        return "Bearer " + token;
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }
}
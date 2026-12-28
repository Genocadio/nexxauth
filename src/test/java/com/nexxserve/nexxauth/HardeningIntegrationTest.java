package com.nexxserve.nexxauth;

import java.util.Base64;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.nexxserve.nexxauth.repository.OrganisationSigningKeyRepository;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Second hardening round: lockout cannot lock the owner out, pre-registered
 * passwords are dropped when the address owner signs in, client tokens cannot
 * reconfigure the organisation, platform lockout, signing-key encryption and
 * revocation, anti-enumeration of code requests, webhook URL rules and
 * no-store responses.
 */
@SpringBootTest
@AutoConfigureMockMvc
class HardeningIntegrationTest {

    private static final int LOCKOUT_THRESHOLD = 10;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganisationSigningKeyRepository signingKeyRepository;

    @MockitoBean
    private NexxnotifyClient nexxnotifyClient;

    @Autowired
    private com.nexxserve.nexxauth.repository.LogEntryRepository logEntryRepository;

    @Autowired
    private com.nexxserve.nexxauth.service.verification.VerificationProperties verificationProperties;

    @BeforeEach
    void resetMock() {
        clearInvocations(nexxnotifyClient);
        when(nexxnotifyClient.isConfigured()).thenReturn(true);
    }

    // --- lockout can't lock the owner out --------------------------------

    @Test
    void lockedAccountCanStillSignInWithACodeAndResetClearsTheLock() throws Exception {
        Fixture f = otpOrg("hd-lock");
        registerOrgUser(f.platform, f.orgId, f.clientKey, "owner", "owner@example.com", "passw0rd1");
        for (int i = 0; i < LOCKOUT_THRESHOLD; i++) {
            passwordLogin(f.platform, f.orgId, f.clientKey, "owner@example.com", "EMAIL", "wrong-" + i);
        }
        // Locked for passwords, even the right one.
        passwordLogin(f.platform, f.orgId, f.clientKey, "owner@example.com", "EMAIL", "passw0rd1")
                .andExpect(status().isUnauthorized());

        // The owner signs in with a code sent to their inbox.
        clearInvocations(nexxnotifyClient);
        String codeToken = requestLoginOtp(f, "owner@example.com");
        otpLogin(f.platform, f.orgId, f.clientKey, "owner@example.com", capturedOtp(), codeToken)
                .andExpect(status().isOk());

        // ...and a password reset lifts the lock.
        clearInvocations(nexxnotifyClient);
        MvcResult req = mockMvc.perform(post(f.platform + "/auth/verifications/request")
                        .header("X-Client-Id", f.clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", f.orgId, "identifier", "owner@example.com",
                                "channel", "EMAIL", "purpose", "PASSWORD_RESET", "delivery", "OTP"))))
                .andExpect(status().isOk())
                .andReturn();
        String resetToken = objectMapper.readTree(req.getResponse().getContentAsString()).get("accessToken").asString();
        mockMvc.perform(post(f.platform + "/auth/password-reset/confirm")
                        .header("X-Client-Id", f.clientKey)
                        .header("Authorization", bearer(resetToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", f.orgId, "identifier", "owner@example.com",
                                "channel", "EMAIL", "token", capturedOtp(), "newPassword", "n3wpassword"))))
                .andExpect(status().is2xxSuccessful());
        passwordLogin(f.platform, f.orgId, f.clientKey, "owner@example.com", "EMAIL", "n3wpassword")
                .andExpect(status().isOk());
    }

    // --- a code is taken with its token, from the IP that asked for it -------

    @Test
    void aSignInCodeGoesWithItsTokenFromItsIpAndARefreshMoveIsLogged() throws Exception {
        Fixture f = otpOrg("hd-bind");
        registerOrgUser(f.platform, f.orgId, f.clientKey, "binder", "binder@example.com", "binderpw1");
        clearInvocations(nexxnotifyClient);

        // Asking to sign in by code: the code is sent, the answer carries the token it goes with.
        MvcResult asked = mockMvc.perform(post(f.platform + "/auth/login")
                        .header("X-Client-Id", f.clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", f.orgId, "identifier", "binder@example.com",
                                "identifierType", "EMAIL", "authType", "OTP"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTION_REQUIRED"))
                .andExpect(jsonPath("$.steps[0].action").value("OTP_NEEDED"))
                .andReturn();
        String codeToken = objectMapper.readTree(asked.getResponse().getContentAsString()).get("actionToken").asString();
        String code = capturedOtp();
        Map<String, Object> withCode = Map.of("organisationId", f.orgId, "identifier", "binder@example.com",
                "identifierType", "EMAIL", "authType", "OTP", "otpCode", code);

        // The code alone, or from another IP, signs nobody in.
        mockMvc.perform(post(f.platform + "/auth/login")
                        .header("X-Client-Id", f.clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(withCode)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(f.platform + "/auth/login")
                        .header("X-Client-Id", f.clientKey)
                        .header("Authorization", bearer(codeToken))
                        .with(r -> { r.setRemoteAddr("198.51.100.7"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(withCode)))
                .andExpect(status().isBadRequest());
        org.junit.jupiter.api.Assertions.assertTrue(logEntryRepository.findAll().stream().anyMatch(e ->
                "ORG_CODE_IP_MISMATCH".equals(e.getEventType()) && e.getDetail() != null
                        && e.getDetail().contains("used_from=198.51.100.7")));

        // With its token, from the IP that asked: a session.
        MvcResult signedIn = mockMvc.perform(post(f.platform + "/auth/login")
                        .header("X-Client-Id", f.clientKey)
                        .header("Authorization", bearer(codeToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(withCode)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTHENTICATED"))
                .andReturn();
        String refresh = objectMapper.readTree(signedIn.getResponse().getContentAsString()).get("refreshToken").asString();

        // A session is not tied to its IP: a refresh from elsewhere works, and is logged.
        mockMvc.perform(post(f.platform + "/auth/refresh")
                        .header("X-Client-Id", f.clientKey)
                        .with(r -> { r.setRemoteAddr("198.51.100.8"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("refreshToken", refresh))))
                .andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertTrue(logEntryRepository.findAll().stream().anyMatch(e ->
                "ORG_REFRESH_IP_CHANGED".equals(e.getEventType()) && e.getDetail() != null
                        && e.getDetail().contains("to=198.51.100.8")));
    }

    @Test
    void anOrganisationCanLetACodeComeFromTheSameNetwork() throws Exception {
        Fixture f = otpOrg("hd-net");
        registerOrgUser(f.platform, f.orgId, f.clientKey, "netuser", "net@example.com", "netuserpw1");
        enable(f.platform, f.orgId, f.boss, Map.of("codeIpBinding", "NETWORK"));
        mockMvc.perform(get(f.org + "/auth-config").header("Authorization", bearer(f.boss)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codeIpBinding").value("NETWORK"))
                .andExpect(jsonPath("$.defaultCodeIpBinding").value("EXACT"));
        Map<String, Object> ask = Map.of("organisationId", f.orgId, "identifier", "net@example.com",
                "identifierType", "EMAIL", "authType", "OTP");

        // Asked from 203.0.113.10: another address in its /24 may send the code back...
        clearInvocations(nexxnotifyClient);
        String token = objectMapper.readTree(mockMvc.perform(post(f.platform + "/auth/login")
                        .header("X-Client-Id", f.clientKey)
                        .with(r -> { r.setRemoteAddr("203.0.113.10"); return r; })
                        .contentType(MediaType.APPLICATION_JSON).content(json(ask)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("actionToken").asString();
        String code = capturedOtp();
        Map<String, Object> withCode = new java.util.HashMap<>(ask);
        withCode.put("otpCode", code);
        // ...but not one on another network.
        mockMvc.perform(post(f.platform + "/auth/login")
                        .header("X-Client-Id", f.clientKey)
                        .header("Authorization", bearer(token))
                        .with(r -> { r.setRemoteAddr("198.51.100.10"); return r; })
                        .contentType(MediaType.APPLICATION_JSON).content(json(withCode)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(f.platform + "/auth/login")
                        .header("X-Client-Id", f.clientKey)
                        .header("Authorization", bearer(token))
                        .with(r -> { r.setRemoteAddr("203.0.113.77"); return r; })
                        .contentType(MediaType.APPLICATION_JSON).content(json(withCode)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTHENTICATED"));

        // Back to the server's rule.
        enable(f.platform, f.orgId, f.boss, Map.of("codeIpBinding", "DEFAULT"));
        mockMvc.perform(get(f.org + "/auth-config").header("Authorization", bearer(f.boss)))
                .andExpect(jsonPath("$.codeIpBinding").value("DEFAULT"));
    }

    @Test
    void duringTheSwitchOverACodeWithoutItsTokenIsLoggedButAWrongTokenIsStillRefused() throws Exception {
        Fixture f = otpOrg("hd-switch");
        registerOrgUser(f.platform, f.orgId, f.clientKey, "switcher", "switch@example.com", "switchpw1");
        registerOrgUser(f.platform, f.orgId, f.clientKey, "other", "other@example.com", "otherpw12");
        verificationProperties.setCodeToken(
                com.nexxserve.nexxauth.service.verification.VerificationProperties.CodeToken.LOG_ONLY);
        try {
            clearInvocations(nexxnotifyClient);
            String othersToken = requestLoginOtp(f, "other@example.com");
            clearInvocations(nexxnotifyClient);
            requestLoginOtp(f, "switch@example.com");
            String code = capturedOtp();
            // Someone else's token: refused even now.
            otpLogin(f.platform, f.orgId, f.clientKey, "switch@example.com", code, othersToken)
                    .andExpect(status().isBadRequest());
            // No token at all (an app not updated yet): signed in, and logged with its client.
            mockMvc.perform(post(f.platform + "/auth/login")
                            .header("X-Client-Id", f.clientKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("organisationId", f.orgId, "identifier", "switch@example.com",
                                    "identifierType", "EMAIL", "authType", "OTP", "otpCode", code))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("AUTHENTICATED"));
            org.junit.jupiter.api.Assertions.assertTrue(logEntryRepository.findAll().stream().anyMatch(e ->
                    "ORG_CODE_TOKEN_MISSING".equals(e.getEventType()) && e.getDetail() != null
                            && e.getDetail().contains("client=" + f.clientKey)));
        } finally {
            verificationProperties.setCodeToken(
                    com.nexxserve.nexxauth.service.verification.VerificationProperties.CodeToken.REQUIRED);
        }
    }

    // --- pre-registration with someone else's address --------------------

    @Test
    void addressOwnerSigningInByCodeDropsAPasswordSomeoneElseSet() throws Exception {
        Fixture f = otpOrg("hd-claim");
        // The attacker registers the victim's address with their own password.
        registerOrgUser(f.platform, f.orgId, f.clientKey, "squatter", "victim@example.com", "attackerpw1");
        MvcResult attackerLogin = passwordLogin(f.platform, f.orgId, f.clientKey,
                "victim@example.com", "EMAIL", "attackerpw1").andExpect(status().isOk()).andReturn();
        String attackerRefresh = objectMapper.readTree(attackerLogin.getResponse().getContentAsString())
                .get("refreshToken").asString();

        // The real owner signs in with a code from their inbox.
        clearInvocations(nexxnotifyClient);
        String codeToken = requestLoginOtp(f, "victim@example.com");
        otpLogin(f.platform, f.orgId, f.clientKey, "victim@example.com", capturedOtp(), codeToken)
                .andExpect(status().isOk());

        // The attacker's password and session are gone.
        passwordLogin(f.platform, f.orgId, f.clientKey, "victim@example.com", "EMAIL", "attackerpw1")
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(f.platform + "/auth/refresh")
                        .header("X-Client-Id", f.clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("refreshToken", attackerRefresh))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void passwordOfAnOwnerWhoAlreadyProvedTheAddressIsKept() throws Exception {
        Fixture f = otpOrg("hd-keep");
        registerOrgUser(f.platform, f.orgId, f.clientKey, "keeper", "keeper@example.com", "keeperpw1");
        // First code sign-in confirms the address and drops the unproven password...
        clearInvocations(nexxnotifyClient);
        String codeToken = requestLoginOtp(f, "keeper@example.com");
        otpLogin(f.platform, f.orgId, f.clientKey, "keeper@example.com", capturedOtp(), codeToken).andExpect(status().isOk());
        // ...a password chosen by the proven owner (reset) is then kept across code sign-ins.
        clearInvocations(nexxnotifyClient);
        MvcResult req = mockMvc.perform(post(f.platform + "/auth/verifications/request")
                        .header("X-Client-Id", f.clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", f.orgId, "identifier", "keeper@example.com",
                                "channel", "EMAIL", "purpose", "PASSWORD_RESET", "delivery", "OTP"))))
                .andExpect(status().isOk()).andReturn();
        String resetToken = objectMapper.readTree(req.getResponse().getContentAsString()).get("accessToken").asString();
        mockMvc.perform(post(f.platform + "/auth/password-reset/confirm")
                        .header("X-Client-Id", f.clientKey)
                        .header("Authorization", bearer(resetToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", f.orgId, "identifier", "keeper@example.com",
                                "channel", "EMAIL", "token", capturedOtp(), "newPassword", "ownerpw123"))))
                .andExpect(status().is2xxSuccessful());
        clearInvocations(nexxnotifyClient);
        String secondToken = requestLoginOtp(f, "keeper@example.com");
        otpLogin(f.platform, f.orgId, f.clientKey, "keeper@example.com", capturedOtp(), secondToken).andExpect(status().isOk());
        passwordLogin(f.platform, f.orgId, f.clientKey, "keeper@example.com", "EMAIL", "ownerpw123")
                .andExpect(status().isOk());
    }

    // --- client static tokens --------------------------------------------

    @Test
    void clientTokenManagesUsersButNotTheSchemaOrOtherClients() throws Exception {
        Fixture f = otpOrg("hd-client");
        MvcResult server = mockMvc.perform(post(f.org + "/clients")
                        .header("Authorization", bearer(f.boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Backend", "type", "SERVER"))))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andReturn();
        JsonNode created = objectMapper.readTree(server.getResponse().getContentAsString());
        String key = created.get("clientKey").asString();
        String token = created.get("token").asString();

        mockMvc.perform(post(f.org + "/users")
                        .header("X-Client-Id", key).header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("firstName", "C", "lastName", "U", "username", "made-by-client",
                                "password", "passw0rd1"))))
                .andExpect(status().isCreated());
        mockMvc.perform(get(f.org + "/user-fields")
                        .header("X-Client-Id", key).header("Authorization", bearer(token)))
                .andExpect(status().isOk());
        mockMvc.perform(post(f.org + "/user-fields")
                        .header("X-Client-Id", key).header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("key", "nickname", "fieldType", "STRING"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(f.org + "/clients")
                        .header("X-Client-Id", key).header("Authorization", bearer(token)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(f.org + "/clients")
                        .header("X-Client-Id", key).header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Rogue", "type", "SERVER"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(f.org + "/keys/rotate")
                        .header("X-Client-Id", key).header("Authorization", bearer(token)))
                .andExpect(status().isForbidden());
    }

    // --- platform console lockout ----------------------------------------

    @Test
    void platformAccountLocksAfterRepeatedBadPasswords() throws Exception {
        registerPlatform("hd-plat@nexx.io", "hd-plat");
        for (int i = 0; i < LOCKOUT_THRESHOLD; i++) {
            // A different IP every time: the per-IP rate limit never applies.
            String ip = "10.9.0." + (i + 1);
            mockMvc.perform(post("/auth/login")
                            .with(r -> { r.setRemoteAddr(ip); return r; })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("email", "hd-plat@nexx.io", "password", "wrong-" + i))))
                    .andExpect(status().isUnauthorized());
        }
        mockMvc.perform(post("/auth/login")
                        .with(r -> { r.setRemoteAddr("10.9.1.1"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "hd-plat@nexx.io", "password", "password1"))))
                .andExpect(status().isUnauthorized());
    }

    // --- signing keys ----------------------------------------------------

    @Test
    void privateSigningKeysAreEncryptedAtRest() throws Exception {
        Fixture f = otpOrg("hd-enc");
        registerOrgUser(f.platform, f.orgId, f.clientKey, "enc", "enc@example.com", "passw0rd1");
        loginPassword(f.platform, f.orgId, f.clientKey, "enc@example.com", "EMAIL", "passw0rd1");
        assertThat(signingKeyRepository.findByOrganisationIdOrderByCreatedAtAsc(f.orgId))
                .isNotEmpty()
                .allSatisfy(k -> assertThat(k.getPrivateKey()).startsWith("enc:v2:"));
    }

    @Test
    void revokedKeyStopsVerifyingAtOnceAndLeavesTheKeyList() throws Exception {
        Fixture f = otpOrg("hd-revoke");
        registerOrgUser(f.platform, f.orgId, f.clientKey, "rev", "rev@example.com", "passw0rd1");
        String access = loginPassword(f.platform, f.orgId, f.clientKey, "rev@example.com", "EMAIL", "passw0rd1");
        mockMvc.perform(get(f.org + "/users/me").header("Authorization", bearer(access)))
                .andExpect(status().isOk());
        String kid = objectMapper.readTree(Base64.getUrlDecoder().decode(access.split("\\.")[0]))
                .get("kid").asString();

        mockMvc.perform(post(f.org + "/keys/" + kid + "/revoke").header("Authorization", bearer(f.boss)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        mockMvc.perform(get(f.org + "/users/me").header("Authorization", bearer(access)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(f.org + "/keys").header("Authorization", bearer(f.boss)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.kid == '" + kid + "')]").isEmpty())
                .andExpect(jsonPath("$[?(@.active == true)]").isNotEmpty());
        // Signing continues with the new key.
        String fresh = loginPassword(f.platform, f.orgId, f.clientKey, "rev@example.com", "EMAIL", "passw0rd1");
        mockMvc.perform(get(f.org + "/users/me").header("Authorization", bearer(fresh)))
                .andExpect(status().isOk());
    }

    // --- enumeration -----------------------------------------------------

    @Test
    void codeRequestsDoNotRevealWhetherAnAddressHasAnAccount() throws Exception {
        Fixture f = otpOrg("hd-enum");
        enable(f.platform, f.orgId, f.boss, Map.of("emailVerificationEnabled", true));
        registerOrgUser(f.platform, f.orgId, f.clientKey, "known", "known@example.com", "passw0rd1");

        for (String purpose : new String[]{"LOGIN_OTP", "EMAIL_VERIFICATION", "PASSWORD_RESET"}) {
            clearInvocations(nexxnotifyClient);
            mockMvc.perform(post(f.platform + "/auth/verifications/request")
                            .header("X-Client-Id", f.clientKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("organisationId", f.orgId, "identifier", "nobody@example.com",
                                    "channel", "EMAIL", "purpose", purpose, "delivery", "OTP"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.accessToken").isNotEmpty())
                    .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
            // ...but nothing is sent to an address nobody registered.
            verify(nexxnotifyClient, never()).sendForOrganisation(any(), any(), any(), anyString(), any());
        }
        verifyEmail(f.platform, f.orgId, f.clientKey, "nobody@example.com", "123456")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid or expired code"));
        verifyEmail(f.platform, f.orgId, f.clientKey, "known@example.com", "123456")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid or expired code"));
    }

    // --- webhook URL -----------------------------------------------------

    @Test
    void webhookEndpointsMustBePublicHttpsAndStayWithinTheirLimits() throws Exception {
        Fixture f = otpOrg("hd-hook");
        String endpoints = f.org + "/webhooks/endpoints";
        for (String bad : new String[]{"http://example.com/hook", "https://localhost/hook",
                "https://user:pw@example.com/hook", "not a url"}) {
            mockMvc.perform(post(endpoints).header("Authorization", bearer(f.boss))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("url", bad, "groups", List.of("USERS")))))
                    .andExpect(status().isBadRequest());
        }
        // A group goes to at most two endpoints.
        for (int i = 1; i <= 2; i++) {
            mockMvc.perform(post(endpoints).header("Authorization", bearer(f.boss))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("url", "https://hooks" + i + ".example.com/n",
                                    "groups", List.of("PAYMENTS")))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.name").value("hooks" + i + ".example.com"));
        }
        mockMvc.perform(post(endpoints).header("Authorization", bearer(f.boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("url", "https://hooks3.example.com/n",
                                "groups", List.of("USERS", "PAYMENTS")))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("PAYMENTS events already go to 2")));
        // The same URL twice is refused.
        mockMvc.perform(post(endpoints).header("Authorization", bearer(f.boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("url", "https://hooks1.example.com/n", "groups", List.of("USERS")))))
                .andExpect(status().isConflict());
        // At most five endpoints.
        for (int i = 3; i <= 5; i++) {
            mockMvc.perform(post(endpoints).header("Authorization", bearer(f.boss))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("url", "https://hooks" + i + ".example.com/n",
                                    "groups", List.of(i == 3 ? "USERS" : i == 4 ? "STEPS" : "NOTIFICATIONS")))))
                    .andExpect(status().isCreated());
        }
        mockMvc.perform(post(endpoints).header("Authorization", bearer(f.boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("url", "https://hooks6.example.com/n", "groups", List.of("USERS")))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(endpoints).header("Authorization", bearer(f.boss)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.endpoints.length()").value(5))
                .andExpect(jsonPath("$.maxEndpoints").value(5))
                .andExpect(jsonPath("$.maxPerGroup").value(2));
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
        enable(platform, orgId, boss, Map.of("otpLoginEnabled", true, "passwordResetEnabled", true));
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
                .header("Authorization", bearer(verificationToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("organisationId", orgId, "identifier", identifier,
                        "identifierType", "EMAIL", "authType", "OTP", "otpCode", code))));
    }

    private org.springframework.test.web.servlet.ResultActions verifyEmail(String platform, long orgId, String clientKey,
                                                                           String identifier, String code) throws Exception {
        return mockMvc.perform(post(platform + "/auth/verifications/verify")
                .header("X-Client-Id", clientKey)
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

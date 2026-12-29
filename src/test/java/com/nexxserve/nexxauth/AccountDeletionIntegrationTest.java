package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.service.verification.VerificationProperties;
import com.nexxserve.nexxauth.entity.OrganisationVerificationToken;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.nexxserve.nexxauth.entity.VerificationPurpose;
import com.nexxserve.nexxauth.repository.LogEntryRepository;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.repository.OrganisationVerificationTokenRepository;
import com.nexxserve.nexxauth.service.notify.NexxnotifyClient;
import com.nexxserve.nexxauth.service.orguser.OrganisationUserDeletionService;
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

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AccountDeletionIntegrationTest {

    private static final String PLATFORM_SLUG = "deltestplatform";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganisationUserRepository userRepository;

    @Autowired
    private OrganisationVerificationTokenRepository verificationTokenRepository;

    @Autowired
    private com.nexxserve.nexxauth.service.verification.OrgVerificationCodes verificationCodes;

    @Autowired
    private LogEntryRepository logEntryRepository;

    @Autowired
    private OrganisationUserDeletionService userService;

    @Autowired
    private VerificationProperties verificationProperties;

    @MockitoBean
    private NexxnotifyClient nexxnotifyClient;

    @BeforeEach
    void resetNotifierMock() {
        clearInvocations(nexxnotifyClient);
        when(nexxnotifyClient.isConfigured()).thenReturn(true);
    }

    @Test
    void testSelfServiceDeleteAndBlockSubsequentLogin() throws Exception {
        String platform = "/" + PLATFORM_SLUG;
        String boss = registerPlatform("del-boss@nexx.io", PLATFORM_SLUG);
        long orgId = createOrganisation(boss, platform);
        String org = platform + "/organisations/" + orgId;
        String clientKey = createClient(boss, org, "Delete Test Client");
        String orgAuth = platform + "/auth";

        // Register user
        String email = "del-user1@nexx.io";
        String username = "deluser1";
        String password = "StrongPassword123!";
        mockMvc.perform(post(orgAuth + "/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "username", username,
                                "firstName", "Delete",
                                "lastName", "Target",
                                "email", email,
                                "password", password))))
                .andExpect(status().isCreated());

        // Login to get token
        String token = login(orgAuth, clientKey, username, password);
        assertNotNull(token);

        // A stolen access token alone is not enough to delete the account.
        mockMvc.perform(delete(org + "/users/me")
                        .header("Authorization", bearer(token)))
                .andExpect(status().isBadRequest());

        // Self-delete with re-authentication via password.
        mockMvc.perform(delete(org + "/users/me")
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("password", password))))
                .andExpect(status().isNoContent());

        // Verify soft-deleted in DB: deleted_at is set, enabled is false
        var userInDb = userRepository.findByOrganisationIdAndEmail(orgId, email).orElseThrow();
        assertTrue(userInDb.isDeleted());
        assertFalse(userInDb.isEnabled());
        assertNotNull(userInDb.getDeletedAt());

        // Attempting to login with deleted account returns 403 Forbidden
        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("identifier", username, "password", password))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("This account has been deleted"));
    }

    @Test
    void testSelfServiceDeleteWithOneTimeCode() throws Exception {
        String platform = "/" + PLATFORM_SLUG + "-otp";
        String slug = PLATFORM_SLUG + "-otp";
        String boss = registerPlatform("del-boss-otp@nexx.io", slug);
        long orgId = createOrganisation(boss, platform);
        String org = platform + "/organisations/" + orgId;
        String clientKey = createClient(boss, org, "Delete Code Client");
        String orgAuth = platform + "/auth";

        String username = "codeuser";
        String email = "delete-code@nexx.io";
        String password = "CodePassword123!";
        mockMvc.perform(post(orgAuth + "/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", username, "firstName", "Code",
                                "email", email, "password", password))))
                .andExpect(status().isCreated());

        String token = login(orgAuth, clientKey, username, password);
        mockMvc.perform(post(org + "/users/me/delete-code")
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("channel", "EMAIL"))))
                .andExpect(status().isOk());

        mockMvc.perform(delete(org + "/users/me")
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("verificationCode", capturedCode(), "channel", "EMAIL"))))
                .andExpect(status().isNoContent());

        var deleted = userRepository.findByOrganisationIdAndEmail(orgId, email).orElseThrow();
        assertTrue(deleted.isDeleted());
        assertFalse(deleted.isEnabled());
    }

    @Test
    void testAdminRestoreClearsDeletedAtAndAllowsLogin() throws Exception {
        String platform = "/" + PLATFORM_SLUG + "-restore";
        String slug = PLATFORM_SLUG + "-restore";
        String boss = registerPlatform("del-boss-r@nexx.io", slug);
        long orgId = createOrganisation(boss, platform);
        String org = platform + "/organisations/" + orgId;
        String clientKey = createClient(boss, org, "Restore Test Client");
        String orgAuth = platform + "/auth";

        String username = "restoreuser";
        String password = "RestorePassword123!";
        mockMvc.perform(post(orgAuth + "/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", username, "firstName", "Restore",
                                "email", "restore-user@nexx.io", "password", password))))
                .andExpect(status().isCreated());

        String userToken = login(orgAuth, clientKey, username, password);
        mockMvc.perform(delete(org + "/users/me")
                        .header("Authorization", bearer(userToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("password", password))))
                .andExpect(status().isNoContent());

        long userId = userRepository.findByOrganisationIdAndUsername(orgId, username).orElseThrow().getId();

        // Deleted accounts are visible to admins through the status filter.
        mockMvc.perform(get(org + "/users")
                        .header("Authorization", bearer(boss))
                        .param("status", "deleted")
                        .param("search", "restore"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value((int) userId))
                .andExpect(jsonPath("$.page.totalElements").value(1));

        mockMvc.perform(post(org + "/users/" + userId + "/restore")
                        .header("Authorization", bearer(boss)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deletedAt").doesNotExist())
                .andExpect(jsonPath("$.enabled").value(true));

        var restored = userRepository.findById(userId).orElseThrow();
        assertFalse(restored.isDeleted());
        assertTrue(restored.isEnabled());

        // The restored user can sign in again.
        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("identifier", username, "password", password))))
                .andExpect(status().isOk());
    }

    @Test
    void testEnablingDeletedUserAlsoRestoresIt() throws Exception {
        String platform = "/" + PLATFORM_SLUG + "-patchrestore";
        String slug = PLATFORM_SLUG + "-patchrestore";
        String boss = registerPlatform("del-boss-pr@nexx.io", slug);
        long orgId = createOrganisation(boss, platform);
        String org = platform + "/organisations/" + orgId;
        String clientKey = createClient(boss, org, "Patch Restore Client");
        String orgAuth = platform + "/auth";

        String username = "patchrestoreuser";
        String password = "PatchRestore123!";
        mockMvc.perform(post(orgAuth + "/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", username, "firstName", "Patch",
                                "email", "patch-restore@nexx.io", "password", password))))
                .andExpect(status().isCreated());

        String userToken = login(orgAuth, clientKey, username, password);
        mockMvc.perform(delete(org + "/users/me")
                        .header("Authorization", bearer(userToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("password", password))))
                .andExpect(status().isNoContent());

        long userId = userRepository.findByOrganisationIdAndUsername(orgId, username).orElseThrow().getId();
        mockMvc.perform(patch(org + "/users/" + userId)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("enabled", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deletedAt").doesNotExist())
                .andExpect(jsonPath("$.enabled").value(true));

        var restored = userRepository.findById(userId).orElseThrow();
        assertFalse(restored.isDeleted());
        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("identifier", username, "password", password))))
                .andExpect(status().isOk());
    }

    @Test
    void testPurgeRedactsAuditAndVerificationTokenPii() throws Exception {
        String platform = "/" + PLATFORM_SLUG + "-purge";
        String slug = PLATFORM_SLUG + "-purge";
        String boss = registerPlatform("del-boss-p@nexx.io", slug);
        long orgId = createOrganisation(boss, platform);
        String org = platform + "/organisations/" + orgId;
        String clientKey = createClient(boss, org, "Purge Test Client");
        String orgAuth = platform + "/auth";

        String username = "purgeuser";
        String email = "purge-user@nexx.io";
        String password = "PurgePassword123!";
        mockMvc.perform(post(orgAuth + "/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", username, "firstName", "Purge",
                                "email", email, "password", password))))
                .andExpect(status().isCreated());

        String userToken = login(orgAuth, clientKey, username, password);
        mockMvc.perform(delete(org + "/users/me")
                        .header("Authorization", bearer(userToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("password", password))))
                .andExpect(status().isNoContent());

        var user = userRepository.findByOrganisationIdAndEmail(orgId, email).orElseThrow();
        user.setDeletedAt(Instant.now().minus(31, ChronoUnit.DAYS));
        userRepository.save(user);

        // A token left behind by an earlier OTP flow keeps the address after
        // the user row is gone (the FK is ON DELETE SET NULL).
        OrganisationVerificationToken token = new OrganisationVerificationToken();
        token.setOrganisation(user.getOrganisation());
        token.setOrganisationUser(user);
        token.setPurpose(VerificationPurpose.LOGIN_OTP);
        token.setChannel(VerificationChannel.EMAIL);
        token.setDelivery(VerificationDelivery.OTP);
        token.setIdentifier(email);
        token.setTokenHash("still-a-hash");
        token.setExpiresAt(Instant.now().plus(1, ChronoUnit.HOURS));
        token.setSentAt(Instant.now());
        verificationTokenRepository.save(token);

        assertTrue(logEntryRepository.findAll().stream()
                .anyMatch(entry -> username.equals(entry.getActor())));

        assertTrue(userService.purgeExpiredSoftDeletedUsers(Instant.now().minus(30, ChronoUnit.DAYS)) >= 1);

        assertTrue(userRepository.findByOrganisationIdAndEmail(orgId, email).isEmpty());
        assertFalse(logEntryRepository.findAll().stream()
                .anyMatch(entry -> username.equals(entry.getActor())));
        assertEquals("redacted", verificationTokenRepository.findById(token.getId()).orElseThrow().getIdentifier());
        assertEquals("redacted", verificationTokenRepository.findById(token.getId()).orElseThrow().getTokenHash());
    }

    @Test
    void testDirectOneStepDeleteEndpointViaCredentials() throws Exception {
        String platform = "/" + PLATFORM_SLUG + "2";
        String boss = registerPlatform("del-boss2@nexx.io", PLATFORM_SLUG + "2");
        long orgId = createOrganisation(boss, platform);
        String org = platform + "/organisations/" + orgId;
        String clientKey = createClient(boss, org, "Delete Direct Client");
        String orgAuth = platform + "/auth";

        String email = "del-direct@nexx.io";
        String username = "deldirect";
        String password = "DirectPassword123!";
        mockMvc.perform(post(orgAuth + "/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "username", username,
                                "firstName", "Direct",
                                "lastName", "Delete",
                                "email", email,
                                "password", password))))
                .andExpect(status().isCreated());

        // Direct delete in 1 step via POST /auth/delete-account
        mockMvc.perform(post(orgAuth + "/delete-account")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("identifier", username, "password", password))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // Subsequent login blocked
        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("identifier", username, "password", password))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("This account has been deleted"));

        // 30-day purge test
        var userInDb = userRepository.findByOrganisationIdAndEmail(orgId, email).orElseThrow();
        userInDb.setDeletedAt(Instant.now().minus(31, ChronoUnit.DAYS));
        userRepository.save(userInDb);

        int purged = userService.purgeExpiredSoftDeletedUsers(Instant.now().minus(30, ChronoUnit.DAYS));
        assertTrue(purged >= 1);
        assertTrue(userRepository.findByOrganisationIdAndEmail(orgId, email).isEmpty());
    }

    @Test
    void testDirectDeleteWithWrongCodesUsesUpTheCode() throws Exception {
        String platform = "/" + PLATFORM_SLUG + "-guess";
        String boss = registerPlatform("del-boss-guess@nexx.io", PLATFORM_SLUG + "-guess");
        long orgId = createOrganisation(boss, platform);
        String org = platform + "/organisations/" + orgId;
        String clientKey = createClient(boss, org, "Delete Guess Client");
        String orgAuth = platform + "/auth";
        // Codes are sent to sign-in addresses, so email must be one.
        mockMvc.perform(patch(org)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("emailCanLogin", true))))
                .andExpect(status().isOk());

        String email = "del-guess@nexx.io";
        mockMvc.perform(post(orgAuth + "/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", "delguess", "firstName", "Guess",
                                "email", email, "password", "GuessPassword123!"))))
                .andExpect(status().isCreated());

        // A sign-in code for the address, as if one had been requested.
        var user = userRepository.findByOrganisationIdAndEmail(orgId, email).orElseThrow();
        var code = new OrganisationVerificationToken();
        code.setOrganisation(user.getOrganisation());
        code.setOrganisationUser(user);
        code.setPurpose(VerificationPurpose.LOGIN_OTP);
        code.setChannel(VerificationChannel.EMAIL);
        code.setDelivery(VerificationDelivery.OTP);
        code.setIdentifier(email);
        code.setTokenHash(verificationCodes.hash("246810"));
        code.setExpiresAt(Instant.now().plus(10, ChronoUnit.MINUTES));
        code.setSentAt(Instant.now());
        verificationTokenRepository.save(code);

        for (int i = 0; i < verificationProperties.getMaxAttempts(); i++) {
            mockMvc.perform(post(orgAuth + "/delete-account")
                            .header("X-Client-Id", clientKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("identifier", email, "verificationCode", "000000"))))
                    .andExpect(status().isUnauthorized());
        }
        // The right code no longer works: wrong guesses used it up.
        mockMvc.perform(post(orgAuth + "/delete-account")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("identifier", email, "verificationCode", "246810"))))
                .andExpect(status().isUnauthorized());
        assertFalse(userRepository.findByOrganisationIdAndEmail(orgId, email).orElseThrow().isDeleted());
    }

    private String registerPlatform(String email, String slug) throws Exception {
        MvcResult res = PlatformSignup.register(mockMvc, objectMapper, Map.of(
                                "firstName", "Boss", "lastName", "User",
                                "email", email, "password", "master-password",
                                "platformName", "Platform " + slug, "platformSlug", slug))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asString();
    }

    private long createOrganisation(String bossToken, String platform) throws Exception {
        MvcResult res = mockMvc.perform(post(platform + "/organisations")
                        .header("Authorization", bearer(bossToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Test Org", "slug", "test-org-" + System.nanoTime()))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asLong();
    }

    private String createClient(String bossToken, String org, String name) throws Exception {
        MvcResult res = mockMvc.perform(post(org + "/clients")
                        .header("Authorization", bearer(bossToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", name, "type", "WEB"))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("clientKey").asString();
    }

    private String login(String orgAuth, String clientKey, String identifier, String password) throws Exception {
        MvcResult result = mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("identifier", identifier, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asString();
    }

    @SuppressWarnings("unchecked")
    private String capturedCode() {
        ArgumentCaptor<Map<String, Object>> variables = ArgumentCaptor.forClass(Map.class);
        verify(nexxnotifyClient).sendForOrganisation(any(),
                org.mockito.ArgumentMatchers.eq(VerificationDelivery.OTP),
                any(VerificationChannel.class), anyString(), variables.capture());
        return (String) variables.getValue().get("code");
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }
}

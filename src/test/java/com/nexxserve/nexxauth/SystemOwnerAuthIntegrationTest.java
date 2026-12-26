package com.nexxserve.nexxauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nexxserve.nexxauth.entity.SystemOwner;
import com.nexxserve.nexxauth.repository.SystemOwnerRepository;
import com.nexxserve.nexxauth.service.system.SystemOwnerSetupTokens;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

/** The system owner: created at startup, set up once by link, and kept apart from every other token. */
@SpringBootTest(properties = "app.system-owner.email=Boot.Owner@Nexx.io")
@AutoConfigureMockMvc
class SystemOwnerAuthIntegrationTest {

    private static final String BOOT_OWNER = "boot.owner@nexx.io";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private SystemOwnerRepository owners;
    @Autowired
    private SystemOwnerSetupTokens setupTokens;
    @Autowired
    private PasswordEncoder encoder;

    @Test
    void startupCreatesTheOwnerWithASetupLinkAndNoPassword() {
        SystemOwner owner = owners.findByEmail(BOOT_OWNER).orElseThrow();
        assertThat(owner.hasPassword()).isFalse();
        assertThat(owner.getSetupTokenHash()).hasSize(64);
        assertThat(owner.getSetupTokenExpiresAt()).isBetween(Instant.now().plus(Duration.ofHours(23)),
                Instant.now().plus(Duration.ofHours(25)));
    }

    @Test
    void theSetupLinkSetsThePasswordOnceAndSignsTheOwnerIn() throws Exception {
        SystemOwner owner = owners.save(new SystemOwner("setup.owner@nexx.io"));
        String token = setupTokens.issue(owner, Instant.now());
        owners.save(owner);

        setUp("not-the-token", "a-long-password-1").andExpect(status().isBadRequest());
        setUp(token, "short").andExpect(status().isBadRequest());
        String access = accessToken(setUp(token, "a-long-password-1").andExpect(status().isOk()));
        mockMvc.perform(get("/system/me").header("Authorization", "Bearer " + access))
                .andExpect(jsonPath("$.email").value("setup.owner@nexx.io"));
        // The link works once.
        setUp(token, "another-password-1").andExpect(status().isBadRequest());
        // An owner awaiting setup cannot sign in, and looks like an unknown account.
        SystemOwner pending = owners.save(new SystemOwner("pending.owner@nexx.io"));
        signIn(pending.getEmail(), "anything-at-all").andExpect(status().isUnauthorized());
    }

    @Test
    void anExpiredSetupLinkIsRefused() throws Exception {
        SystemOwner owner = owners.save(new SystemOwner("expired.owner@nexx.io"));
        String token = setupTokens.issue(owner, Instant.now().minus(Duration.ofDays(2)));
        owners.save(owner);
        setUp(token, "a-long-password-1").andExpect(status().isBadRequest());
    }

    @Test
    void ownerTokensWorkOnlyOnTheSystemApiAndNothingElseWorksThere() throws Exception {
        String owner = SystemOwnerAccess.signIn(mockMvc, objectMapper, owners, encoder, "only.system@nexx.io");
        mockMvc.perform(get("/system/overview").header("Authorization", "Bearer " + owner))
                .andExpect(status().isOk());
        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + owner))
                .andExpect(status().isUnauthorized());

        String platformUser = PlatformSignup.accessToken(objectMapper, PlatformSignup.register(mockMvc, objectMapper,
                Map.of("firstName", "F", "lastName", "L", "email", "sys-boss@nexx.io", "password", "password1",
                        "platformName", "Sys Boss", "platformSlug", "sys-boss")).andReturn());
        mockMvc.perform(get("/sys-boss").header("Authorization", "Bearer " + owner))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/system/overview").header("Authorization", "Bearer " + platformUser))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/system/platforms")).andExpect(status().isUnauthorized());
        // "system" can never be taken as a platform slug.
        mockMvc.perform(post("/platforms").header("Authorization", "Bearer " + platformUser)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "System", "slug", "system"))))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void changingThePasswordEndsEveryEarlierSession() throws Exception {
        String old = SystemOwnerAccess.signIn(mockMvc, objectMapper, owners, encoder, "rotate.owner@nexx.io");
        String fresh = accessToken(mockMvc.perform(post("/system/me/password").header("Authorization", "Bearer " + old)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", SystemOwnerAccess.PASSWORD, "newPassword", "a-new-password-22"))))
                .andExpect(status().isOk()));
        mockMvc.perform(get("/system/me").header("Authorization", "Bearer " + old))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/system/me").header("Authorization", "Bearer " + fresh))
                .andExpect(status().isOk());
    }

    @Test
    void repeatedWrongPasswordsLockTheOwnerOut() throws Exception {
        SystemOwnerAccess.signIn(mockMvc, objectMapper, owners, encoder, "locked.owner@nexx.io");
        for (int i = 0; i < 10; i++) {
            signIn("locked.owner@nexx.io", "wrong-password").andExpect(status().isUnauthorized());
        }
        signIn("locked.owner@nexx.io", SystemOwnerAccess.PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test
    void aDisabledOwnerIsSignedOutAtOnce() throws Exception {
        String token = SystemOwnerAccess.signIn(mockMvc, objectMapper, owners, encoder, "disabled.owner@nexx.io");
        SystemOwner owner = owners.findByEmail("disabled.owner@nexx.io").orElseThrow();
        owner.setEnabled(false);
        owners.save(owner);
        mockMvc.perform(get("/system/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
        signIn("disabled.owner@nexx.io", SystemOwnerAccess.PASSWORD).andExpect(status().isUnauthorized());
    }

    private ResultActions setUp(String token, String password) throws Exception {
        return mockMvc.perform(post("/system/setup").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("token", token, "password", password))));
    }

    private ResultActions signIn(String email, String password) throws Exception {
        return mockMvc.perform(post("/system/sign-in").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))));
    }

    private String accessToken(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString())
                .get("accessToken").asString();
    }
}

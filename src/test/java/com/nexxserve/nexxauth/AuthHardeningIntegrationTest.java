package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.repository.PlatformUserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AuthHardeningIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PlatformUserRepository platformUserRepository;

    @Test
    void removedMemberLosesPlatformAccessImmediately() throws Exception {
        String superAccess = tokenOf(register("boss@hardening.com", "Boss Co", "password1"));
        MvcResult worker = PlatformSignup.addMember(mockMvc, objectMapper, superAccess, "boss-co",
                Map.of("firstName", "Worker", "lastName", "One",
                        "email", "worker@hardening.com", "password", "password1"), null);
        long workerId = PlatformSignup.accountId(objectMapper, worker);
        String workerAccess = login("worker@hardening.com", "password1");

        // The token reaches the platform while the account is a member...
        mockMvc.perform(get("/boss-co").header("Authorization", bearer(workerAccess)))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/boss-co/members/" + workerId).header("Authorization", bearer(superAccess)))
                .andExpect(status().isNoContent());

        // ...and loses it at once when removed; the account itself still works.
        mockMvc.perform(get("/boss-co").header("Authorization", bearer(workerAccess)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/auth/me").header("Authorization", bearer(workerAccess)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.platforms.length()").value(0));
    }

    @Test
    void disabledAccountAccessTokenIsRejectedImmediately() throws Exception {
        MvcResult register = register("disabled@hardening.com", "Disabled Co", "password1");
        String access = tokenOf(register);
        mockMvc.perform(get("/auth/me").header("Authorization", bearer(access)))
                .andExpect(status().isOk());

        var account = platformUserRepository.findByEmail("disabled@hardening.com").orElseThrow();
        account.setEnabled(false);
        platformUserRepository.save(account);

        mockMvc.perform(get("/auth/me").header("Authorization", bearer(access)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void passwordChangeRevokesRefreshTokens() throws Exception {
        MvcResult register = register("pw@hardening.com", "Pw Co", "password1");
        String access = tokenOf(register);
        String refresh = refreshOf(register);

        mockMvc.perform(post("/auth/me/password")
                        .header("Authorization", bearer(access))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "currentPassword", "password1",
                                "newPassword", "new-password1"))))
                .andExpect(status().isNoContent());

        // The old refresh token must not work anymore.
        mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("refreshToken", refresh))))
                .andExpect(status().isUnauthorized());

        // And the new password must actually be in effect (regression: a bulk
        // revoke used to clear the persistence context and lose the update).
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "pw@hardening.com", "password", "new-password1"))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "pw@hardening.com", "password", "password1"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void emailLoginIsCaseInsensitive() throws Exception {
        MvcResult register = register("MixedCase@Test.com", "Case Co", "password1");
        String email = objectMapper.readTree(register.getResponse().getContentAsString())
                .path("user").path("email").asString();
        assert email.equals("mixedcase@test.com") : "email was not normalized: " + email;

        // Different casing must still authenticate against the same account.
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "MIXEDCASE@test.COM", "password", "password1"))))
                .andExpect(status().isOk());
    }

    @Test
    void refreshTokenReuseRevokesWholeFamily() throws Exception {
        MvcResult register = register("reuse@hardening.com", "Reuse Co", "password1");
        String refresh1 = refreshOf(register);

        MvcResult refresh = mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("refreshToken", refresh1))))
                .andExpect(status().isOk())
                .andReturn();
        String refresh2 = objectMapper.readTree(refresh.getResponse().getContentAsString())
                .get("refreshToken").asString();

        // Replaying the already-rotated token is treated as theft...
        mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("refreshToken", refresh1))))
                .andExpect(status().isUnauthorized());

        // ...and the whole token family is revoked, including the fresh one.
        mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("refreshToken", refresh2))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void blankOptionalFieldsAreRejected() throws Exception {
        String access = tokenOf(register("blank@hardening.com", "Blank Co", "password1"));

        mockMvc.perform(patch("/auth/me")
                        .header("Authorization", bearer(access))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("firstName"));
    }

    // --- helpers ---

    private MvcResult register(String email, String platformName, String password) throws Exception {
        return PlatformSignup.register(mockMvc, objectMapper, Map.of(
                                "firstName", "F",
                                "lastName", "L",
                                "email", email,
                                "password", password,
                                "platformName", platformName))
                .andExpect(status().isCreated())
                .andReturn();
    }

    private String login(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asString();
    }

    private String tokenOf(MvcResult registerResult) throws Exception {
        return objectMapper.readTree(registerResult.getResponse().getContentAsString()).get("accessToken").asString();
    }

    private String refreshOf(MvcResult registerResult) throws Exception {
        return objectMapper.readTree(registerResult.getResponse().getContentAsString()).get("refreshToken").asString();
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }
}

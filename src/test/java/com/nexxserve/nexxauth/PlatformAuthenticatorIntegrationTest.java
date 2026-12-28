package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.entity.PlatformMembership;
import com.nexxserve.nexxauth.entity.Role;
import com.nexxserve.nexxauth.repository.PlatformMembershipRepository;
import com.nexxserve.nexxauth.repository.PlatformRepository;
import com.nexxserve.nexxauth.repository.PlatformUserRepository;
import com.nexxserve.nexxauth.util.Totp;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Console accounts with an authenticator app (TOTP): setting it up, signing
 * in with its codes or a recovery code, and a platform that requires two-step
 * sign-in for its super users. Email is off here, as in most tests.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PlatformAuthenticatorIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PlatformUserRepository platformUsers;

    @Autowired
    private PlatformRepository platforms;

    @Autowired
    private PlatformMembershipRepository memberships;

    @Test
    void anAuthenticatorAppBecomesTheSecondSignInStep() throws Exception {
        String email = email();
        String access = register(email);

        // Setting it up takes the password; the secret does nothing until a code confirms it.
        perform(post("/auth/me/authenticator"), access, Map.of("currentPassword", "wrongpass1"))
                .andExpect(status().isUnauthorized());
        JsonNode setup = json(perform(post("/auth/me/authenticator"), access, Map.of("currentPassword", "password1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.otpauthUri").value(org.hamcrest.Matchers.startsWith("otpauth://totp/NexxAuth"))));
        byte[] secret = Totp.fromBase32(setup.get("secret").asText());
        login(email).andExpect(jsonPath("$.accessToken").isNotEmpty());

        perform(post("/auth/me/authenticator/confirm"), access, Map.of("code", "000000"))
                .andExpect(status().isBadRequest());
        JsonNode recovery = json(perform(post("/auth/me/authenticator/confirm"), access, Map.of("code", code(secret, 0)))
                .andExpect(status().isOk()));
        assertThat(recovery.get("codes")).hasSize(10);
        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + access))
                .andExpect(jsonPath("$.authenticatorEnabled").value(true))
                .andExpect(jsonPath("$.recoveryCodesLeft").value(10));

        // The password alone no longer signs in; the code it confirmed with cannot be used again.
        String ticket = challenge(email);
        verify(ticket, code(secret, 0)).andExpect(status().isBadRequest());
        verify(ticket, code(secret, 1)).andExpect(status().isOk()).andExpect(jsonPath("$.accessToken").isNotEmpty());
        verify(ticket, code(secret, 1)).andExpect(status().isBadRequest());

        // A recovery code works once.
        String recoveryCode = recovery.get("codes").get(0).asText();
        verify(challenge(email), recoveryCode.toUpperCase()).andExpect(status().isOk());
        verify(challenge(email), recoveryCode).andExpect(status().isBadRequest());
        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + access))
                .andExpect(jsonPath("$.recoveryCodesLeft").value(9));

        // Five wrong codes end the sign-in, even before the right one.
        String tried = challenge(email);
        for (int i = 0; i < 5; i++) {
            verify(tried, "999999").andExpect(status().isBadRequest());
        }
        verify(tried, recovery.get("codes").get(1).asText()).andExpect(status().isBadRequest());

        // Removed, the password signs in straight away again.
        perform(post("/auth/me/authenticator/remove"), access, Map.of("currentPassword", "password1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticatorEnabled").value(false));
        login(email).andExpect(jsonPath("$.accessToken").isNotEmpty());
    }

    @Test
    void aPlatformCanRequireTwoStepSignInForItsSuperUsers() throws Exception {
        String email = email();
        String access = register(email);
        Platform platform = new Platform();
        platform.setName("Strict");
        platform.setSlug("strict-" + SEQ.incrementAndGet() + "-" + System.nanoTime() % 100000);
        platform.setSuperUserTwoStepRequired(true);
        platforms.save(platform);
        memberships.save(new PlatformMembership(platform, platformUsers.findByEmail(email).orElseThrow(),
                Role.SUPER_USER));

        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + access))
                .andExpect(jsonPath("$.twoStepRequired").value(true));
        // No authenticator and no email: the sign-in fails closed.
        mockMvc.perform(json(post("/auth/login"), Map.of("email", email, "password", "password1")))
                .andExpect(status().isServiceUnavailable());

        // With an authenticator it asks for its code, and the app cannot be dropped while email is off.
        byte[] secret = Totp.fromBase32(json(perform(post("/auth/me/authenticator"), access,
                Map.of("currentPassword", "password1"))).get("secret").asText());
        perform(post("/auth/me/authenticator/confirm"), access, Map.of("code", code(secret, 0)))
                .andExpect(status().isOk());
        verify(challenge(email), code(secret, 1)).andExpect(status().isOk());
        perform(post("/auth/me/authenticator/remove"), access, Map.of("currentPassword", "password1"))
                .andExpect(status().isBadRequest());
        perform(put("/auth/me/two-factor"), access, Map.of("enabled", false, "currentPassword", "password1"))
                .andExpect(status().isOk());
    }

    // --- helpers -------------------------------------------------------------

    /** The code for the time step {@code offset} steps from now. */
    private static String code(byte[] secret, int offset) {
        return Totp.code(secret, Totp.stepAt(Instant.now().getEpochSecond()) + offset);
    }

    private String register(String email) throws Exception {
        return json(mockMvc.perform(json(post("/auth/register"), Map.of("firstName", "Ada", "lastName", "Lovelace",
                "email", email, "password", "password1"))).andExpect(status().isCreated()))
                .get("accessToken").asText();
    }

    private ResultActions login(String email) throws Exception {
        return mockMvc.perform(json(post("/auth/login"), Map.of("email", email, "password", "password1")))
                .andExpect(status().isOk());
    }

    private String challenge(String email) throws Exception {
        return json(login(email).andExpect(jsonPath("$.accessToken").doesNotExist()))
                .get("authenticator").get("ticket").asText();
    }

    private ResultActions verify(String ticket, String code) throws Exception {
        return mockMvc.perform(json(post("/auth/authenticator/verify"), Map.of("ticket", ticket, "code", code)));
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, String access, Map<String, ?> body)
            throws Exception {
        return mockMvc.perform(json(request, body).header("Authorization", "Bearer " + access));
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, Map<String, ?> body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
    }

    private JsonNode json(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static String email() {
        return "authenticator-" + SEQ.incrementAndGet() + "-" + System.nanoTime() + "@example.com";
    }
}

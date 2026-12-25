package com.nexxserve.nexxauth;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import java.util.HashMap;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Console sign-up for tests. Signing up creates only an account; the platform
 * is a second step ({@code POST /platforms}), and other members join by
 * accepting an invitation.
 */
final class PlatformSignup {

    private PlatformSignup() {
    }

    /**
     * Signs up with {@code body} and, when it names a {@code platformName}
     * (and optionally {@code platformSlug}), creates that platform as the new
     * account. Returns the sign-up's result, whose access token works for the
     * platform straight away.
     */
    static ResultActions register(MockMvc mockMvc, ObjectMapper objectMapper, Map<String, ?> body) throws Exception {
        Map<String, Object> account = new HashMap<>(body);
        Object name = account.remove("platformName");
        Object slug = account.remove("platformSlug");
        ResultActions registered = mockMvc.perform(post("/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(account)));
        MvcResult result = registered.andReturn();
        if (name != null && result.getResponse().getStatus() == 201) {
            Map<String, Object> platform = new HashMap<>();
            platform.put("name", name);
            if (slug != null) platform.put("slug", slug);
            mockMvc.perform(post("/platforms")
                            .header("Authorization", "Bearer " + accessToken(objectMapper, result))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(platform)))
                    .andExpect(status().isCreated());
        }
        return registered;
    }

    /**
     * Adds a member to {@code platformSlug} the way people join: signs up an
     * account, has the super user ({@code bossToken}) invite its email with
     * {@code role}, and accepts. Returns the member's sign-up result.
     */
    static MvcResult addMember(MockMvc mockMvc, ObjectMapper objectMapper, String bossToken, String platformSlug,
                               Map<String, ?> account, String role) throws Exception {
        MvcResult registered = register(mockMvc, objectMapper, account)
                .andExpect(status().isCreated()).andReturn();
        String token = invite(mockMvc, objectMapper, bossToken, platformSlug, (String) account.get("email"), role);
        mockMvc.perform(post("/invitations/accept")
                        .header("Authorization", "Bearer " + accessToken(objectMapper, registered))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", token))))
                .andExpect(status().isOk());
        return registered;
    }

    /** Invites {@code email} to {@code platformSlug}; returns the link's token. */
    static String invite(MockMvc mockMvc, ObjectMapper objectMapper, String bossToken, String platformSlug,
                         String email, String role) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("email", email);
        if (role != null) body.put("role", role);
        MvcResult sent = mockMvc.perform(post("/" + platformSlug + "/invitations")
                        .header("Authorization", "Bearer " + bossToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(sent.getResponse().getContentAsString()).get("token").asString();
    }

    static String accessToken(ObjectMapper objectMapper, MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asString();
    }

    static long accountId(ObjectMapper objectMapper, MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("user").get("id").asLong();
    }
}

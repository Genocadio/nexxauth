package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.repository.PlatformInvitationRepository;
import com.nexxserve.nexxauth.util.Hashes;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Joining a platform by invitation: the link's token plus the invited email. */
@SpringBootTest
@AutoConfigureMockMvc
class PlatformInvitationIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PlatformInvitationRepository invitationRepository;

    @Test
    void invitedPersonSignsUpAndJoinsWithTheInvitedRole() throws Exception {
        String boss = owner("inv-boss@nexx.io", "inv-join");
        MvcResult sent = mockMvc.perform(post("/inv-join/invitations")
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "New.Person@Nexx.io", "role", "SUPER_USER"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.invitation.email").value("new.person@nexx.io"))
                .andExpect(jsonPath("$.invitation.status").value("PENDING"))
                .andExpect(jsonPath("$.invitation.invitedBy").value("inv-boss@nexx.io"))
                .andReturn();
        String token = objectMapper.readTree(sent.getResponse().getContentAsString()).get("token").asString();
        // Only the token's hash is stored.
        assertThat(invitationRepository.findAll()).noneMatch(i -> token.equals(i.getTokenHash()));

        // Anyone holding the link sees what it is for, without signing in.
        answer("preview", token, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.platformSlug").value("inv-join"))
                .andExpect(jsonPath("$.email").value("new.person@nexx.io"))
                .andExpect(jsonPath("$.role").value("SUPER_USER"));

        String invitee = signUp("new.person@nexx.io");
        answer("accept", token, invitee)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value("inv-join"))
                .andExpect(jsonPath("$.role").value("SUPER_USER"));
        mockMvc.perform(get("/inv-join/organisations").header("Authorization", bearer(invitee)))
                .andExpect(status().isOk());

        // Single use: the link is spent, and no longer listed as pending.
        answer("preview", token, null).andExpect(status().isNotFound());
        answer("accept", token, invitee).andExpect(status().isNotFound());
        mockMvc.perform(get("/inv-join/invitations").header("Authorization", bearer(boss)))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void sendingDoesNotRevealWhetherTheEmailHasAnAccount() throws Exception {
        String boss = owner("inv-enum@nexx.io", "inv-enum");
        signUp("has-account@nexx.io");
        JsonNode existing = sent(invite(boss, "inv-enum", "has-account@nexx.io"));
        JsonNode unknown = sent(invite(boss, "inv-enum", "no-account@nexx.io"));

        assertThat(existing.get("invitation").propertyNames()).isEqualTo(unknown.get("invitation").propertyNames());
        assertThat(existing.get("invitation").get("status").asString()).isEqualTo("PENDING");
        assertThat(unknown.get("invitation").get("status").asString()).isEqualTo("PENDING");
    }

    @Test
    void onlyTheInvitedEmailCanAnswerALeakedLink() throws Exception {
        String boss = owner("inv-leak@nexx.io", "inv-leak");
        String token = PlatformSignup.invite(mockMvc, objectMapper, boss, "inv-leak", "victim@nexx.io", null);

        String attacker = signUp("attacker@nexx.io");
        answer("accept", token, attacker).andExpect(status().isForbidden());
        answer("decline", token, attacker).andExpect(status().isForbidden());
        mockMvc.perform(get("/inv-leak").header("Authorization", bearer(attacker)))
                .andExpect(status().isForbidden());

        // Still open for the real invitee, who joins read-only by default.
        answer("accept", token, signUp("victim@nexx.io"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("READ_ONLY"));
        // Answering needs a signed-in account.
        answer("accept", token, null).andExpect(status().isUnauthorized());
    }

    @Test
    void resendingReplacesTheLinkAndRevokingCancelsIt() throws Exception {
        String boss = owner("inv-resend@nexx.io", "inv-resend");
        JsonNode first = sent(invite(boss, "inv-resend", "late@nexx.io"));
        long id = first.get("invitation").get("id").asLong();

        JsonNode second = sent(mockMvc.perform(post("/inv-resend/invitations/" + id + "/resend")
                .header("Authorization", bearer(boss))));
        answer("preview", first.get("token").asString(), null).andExpect(status().isNotFound());
        answer("preview", second.get("token").asString(), null).andExpect(status().isOk());

        // Inviting the same email again replaces the pending invitation too.
        JsonNode third = sent(invite(boss, "inv-resend", "late@nexx.io"));
        answer("preview", second.get("token").asString(), null).andExpect(status().isNotFound());

        mockMvc.perform(delete("/inv-resend/invitations/" + third.get("invitation").get("id").asLong())
                        .header("Authorization", bearer(boss)))
                .andExpect(status().isNoContent());
        answer("accept", third.get("token").asString(), signUp("late@nexx.io")).andExpect(status().isNotFound());
    }

    @Test
    void expiredAndDeclinedInvitationsCannotBeUsed() throws Exception {
        String boss = owner("inv-expiry@nexx.io", "inv-expiry");
        String expired = PlatformSignup.invite(mockMvc, objectMapper, boss, "inv-expiry", "slow@nexx.io", null);
        var invitation = invitationRepository.findByTokenHash(Hashes.sha256Hex(expired)).orElseThrow();
        invitation.setExpiresAt(Instant.now().minusSeconds(1));
        invitationRepository.save(invitation);
        String slow = signUp("slow@nexx.io");
        answer("preview", expired, null).andExpect(status().isNotFound());
        answer("accept", expired, slow).andExpect(status().isNotFound());

        String declined = PlatformSignup.invite(mockMvc, objectMapper, boss, "inv-expiry", "slow@nexx.io", null);
        answer("decline", declined, slow).andExpect(status().isNoContent());
        answer("accept", declined, slow).andExpect(status().isNotFound());
        mockMvc.perform(get("/inv-expiry").header("Authorization", bearer(slow)))
                .andExpect(status().isForbidden());
    }

    @Test
    void membersAndReadOnlyMembersCannotInvite() throws Exception {
        String boss = owner("inv-ro@nexx.io", "inv-ro");
        String reader = PlatformSignup.accessToken(objectMapper, PlatformSignup.addMember(mockMvc, objectMapper,
                boss, "inv-ro", account("inv-reader@nexx.io"), "READ_ONLY"));
        invite(reader, "inv-ro", "friend@nexx.io").andExpect(status().isForbidden());
        mockMvc.perform(get("/inv-ro/invitations").header("Authorization", bearer(reader)))
                .andExpect(status().isForbidden());
        // Already a member: nothing to invite.
        invite(boss, "inv-ro", "inv-reader@nexx.io").andExpect(status().isConflict());
        // Outsiders cannot invite to someone else's platform.
        invite(signUp("inv-outsider@nexx.io"), "inv-ro", "friend@nexx.io").andExpect(status().isForbidden());
    }

    private String owner(String email, String slug) throws Exception {
        return PlatformSignup.accessToken(objectMapper, PlatformSignup.register(mockMvc, objectMapper, Map.of(
                        "firstName", "F", "lastName", "L", "email", email, "password", "password1",
                        "platformName", "Platform " + slug, "platformSlug", slug))
                .andExpect(status().isCreated()).andReturn());
    }

    private String signUp(String email) throws Exception {
        return PlatformSignup.accessToken(objectMapper, PlatformSignup.register(mockMvc, objectMapper, account(email))
                .andExpect(status().isCreated()).andReturn());
    }

    private static Map<String, String> account(String email) {
        return Map.of("firstName", "F", "lastName", "L", "email", email, "password", "password1");
    }

    private ResultActions invite(String token, String slug, String email) throws Exception {
        return mockMvc.perform(post("/" + slug + "/invitations")
                .header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("email", email))));
    }

    private JsonNode sent(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andExpect(status().is2xxSuccessful()).andReturn()
                .getResponse().getContentAsString());
    }

    private ResultActions answer(String action, String invitationToken, String accessToken) throws Exception {
        var request = post("/invitations/" + action)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("token", invitationToken)));
        if (accessToken != null) request.header("Authorization", bearer(accessToken));
        return mockMvc.perform(request);
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }
}

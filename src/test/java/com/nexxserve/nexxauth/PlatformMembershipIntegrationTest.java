package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.repository.PlatformUserRepository;
import com.nexxserve.nexxauth.service.maintenance.AbandonedAccountCleanup;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Accounts, their platforms and their roles in each. */
@SpringBootTest
@AutoConfigureMockMvc
class PlatformMembershipIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PlatformUserRepository platformUserRepository;

    @Autowired
    private AbandonedAccountCleanup cleanup;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void signUpGivesAnAccountWithNoPlatformUntilItCreatesOne() throws Exception {
        String token = signUp("mem-new@nexx.io");
        mockMvc.perform(get("/auth/me").header("Authorization", bearer(token)))
                .andExpect(jsonPath("$.platforms.length()").value(0));
        owner("mem-other@nexx.io", "mem-other");
        mockMvc.perform(get("/mem-other").header("Authorization", bearer(token)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/platforms").header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Mine", "slug", "mem-mine"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userCount").value(1));
        // Recorded in the new platform's own logs, though the request path names no platform.
        assertThat(jdbc.queryForObject("""
                select count(*) from log_entries
                where event_type = 'PLATFORM_CREATED'
                  and platform_id = (select id from platforms where slug = 'mem-mine')""", Long.class))
                .isEqualTo(1L);
        // The same token works for the new platform at once: roles are looked up per request.
        mockMvc.perform(get("/mem-mine").header("Authorization", bearer(token)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/auth/me").header("Authorization", bearer(token)))
                .andExpect(jsonPath("$.platforms[0].slug").value("mem-mine"))
                .andExpect(jsonPath("$.platforms[0].role").value("SUPER_USER"));
        // Platforms are created by signed-in accounts only.
        mockMvc.perform(post("/platforms").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Anon"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void oneAccountHasItsOwnRoleInEachPlatform() throws Exception {
        String ownA = owner("mem-a@nexx.io", "mem-a");
        String ownB = owner("mem-b@nexx.io", "mem-b");
        String token = PlatformSignup.invite(mockMvc, objectMapper, ownB, "mem-b", "mem-a@nexx.io", null);
        mockMvc.perform(post("/invitations/accept").header("Authorization", bearer(ownA))
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("token", token))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/auth/me").header("Authorization", bearer(ownA)))
                .andExpect(jsonPath("$.platforms.length()").value(2))
                .andExpect(jsonPath("$.platforms[0].role").value("SUPER_USER"))
                .andExpect(jsonPath("$.platforms[1].slug").value("mem-b"))
                .andExpect(jsonPath("$.platforms[1].role").value("READ_ONLY"));
        // Super user in its own platform, read-only in the other.
        createOrganisation(ownA, "mem-a").andExpect(status().isCreated());
        createOrganisation(ownA, "mem-b").andExpect(status().isForbidden());
        mockMvc.perform(get("/mem-b/organisations").header("Authorization", bearer(ownA)))
                .andExpect(status().isOk());
    }

    @Test
    void aPlatformAlwaysKeepsASuperUser() throws Exception {
        String boss = owner("mem-last@nexx.io", "mem-last");
        long bossId = idOf(boss);
        changeRole(boss, "mem-last", bossId, "READ_ONLY").andExpect(status().isConflict());
        mockMvc.perform(delete("/mem-last/members/me").header("Authorization", bearer(boss)))
                .andExpect(status().isConflict());
        mockMvc.perform(delete("/mem-last/members/" + bossId).header("Authorization", bearer(boss)))
                .andExpect(status().isConflict());

        MvcResult second = PlatformSignup.addMember(mockMvc, objectMapper, boss, "mem-last",
                account("mem-second@nexx.io"), null);
        long secondId = PlatformSignup.accountId(objectMapper, second);
        changeRole(boss, "mem-last", secondId, "SUPER_USER").andExpect(status().isOk());
        // With another super user the first may step down and leave.
        changeRole(boss, "mem-last", bossId, "READ_ONLY").andExpect(status().isOk());
        mockMvc.perform(delete("/mem-last/members/me").header("Authorization", bearer(boss)))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/mem-last").header("Authorization", bearer(boss)))
                .andExpect(status().isForbidden());
    }

    @Test
    void readOnlyMembersCanLeaveButNotManageMembers() throws Exception {
        String boss = owner("mem-ro-boss@nexx.io", "mem-ro");
        String reader = PlatformSignup.accessToken(objectMapper, PlatformSignup.addMember(mockMvc, objectMapper,
                boss, "mem-ro", account("mem-ro-reader@nexx.io"), null));
        long bossId = idOf(boss);
        changeRole(reader, "mem-ro", idOf(reader), "SUPER_USER").andExpect(status().isForbidden());
        mockMvc.perform(delete("/mem-ro/members/" + bossId).header("Authorization", bearer(reader)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/mem-ro/members").header("Authorization", bearer(reader)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        mockMvc.perform(delete("/mem-ro/members/me").header("Authorization", bearer(reader)))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/mem-ro/members").header("Authorization", bearer(boss)))
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void accountsThatNeverJoinAPlatformAreRemovedAfterAnHour() throws Exception {
        String boss = owner("mem-clean-boss@nexx.io", "mem-clean");
        signUp("mem-abandoned@nexx.io");
        signUp("mem-recent@nexx.io");
        signUp("mem-invited@nexx.io");
        PlatformSignup.invite(mockMvc, objectMapper, boss, "mem-clean", "mem-invited@nexx.io", null);
        String leaver = PlatformSignup.accessToken(objectMapper, PlatformSignup.addMember(mockMvc, objectMapper,
                boss, "mem-clean", account("mem-leaver@nexx.io"), null));
        mockMvc.perform(delete("/mem-clean/members/me").header("Authorization", bearer(leaver)))
                .andExpect(status().isNoContent());
        for (String email : new String[]{"mem-clean-boss@nexx.io", "mem-abandoned@nexx.io",
                "mem-invited@nexx.io", "mem-leaver@nexx.io"}) {
            signedUpAgo(email, Duration.ofMinutes(61));
        }

        cleanup.purge();

        assertThat(platformUserRepository.findByEmail("mem-abandoned@nexx.io")).isEmpty();
        // Recent sign-ups, accounts with an open invitation, and accounts that
        // once joined a platform are kept.
        assertThat(platformUserRepository.findByEmail("mem-recent@nexx.io")).isPresent();
        assertThat(platformUserRepository.findByEmail("mem-invited@nexx.io")).isPresent();
        assertThat(platformUserRepository.findByEmail("mem-leaver@nexx.io")).isPresent();
        assertThat(platformUserRepository.findByEmail("mem-clean-boss@nexx.io")).isPresent();
    }

    private void signedUpAgo(String email, Duration ago) {
        jdbc.update("update platform_users set created_at = ? where email = ?",
                Timestamp.from(Instant.now().minus(ago)), email);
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

    private long idOf(String token) throws Exception {
        return objectMapper.readTree(mockMvc.perform(get("/auth/me").header("Authorization", bearer(token)))
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    private org.springframework.test.web.servlet.ResultActions changeRole(String token, String slug, long accountId,
                                                                          String role) throws Exception {
        return mockMvc.perform(patch("/" + slug + "/members/" + accountId)
                .header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("role", role))));
    }

    private org.springframework.test.web.servlet.ResultActions createOrganisation(String token, String slug)
            throws Exception {
        return mockMvc.perform(post("/" + slug + "/organisations")
                .header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("name", "Org", "slug", "org-" + System.nanoTime()))));
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }
}

package com.nexxserve.nexxauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.repository.PlatformRepository;
import com.nexxserve.nexxauth.repository.SystemOwnerRepository;
import com.nexxserve.nexxauth.service.platform.PlatformServicePolicy;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** What the system owner sees and switches across platforms, and what platforms keep for themselves. */
@SpringBootTest
@AutoConfigureMockMvc
class SystemOwnerPlatformIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private SystemOwnerRepository owners;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private PlatformServicePolicy policy;
    @Autowired
    private PlatformRepository platforms;
    @Autowired
    private JdbcTemplate jdbc;

    private String owner;

    @BeforeEach
    void signIn() throws Exception {
        owner = SystemOwnerAccess.signIn(mockMvc, objectMapper, owners, encoder, "platforms.owner@nexx.io");
    }

    @Test
    void theOwnerSeesEveryPlatformWithItsSize() throws Exception {
        String boss = platform("sop-size");
        organisation(boss, "sop-size", "sop-size-org");
        mockMvc.perform(get("/system/platforms").header("Authorization", bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.slug == 'sop-size')].organisations").value(1))
                .andExpect(jsonPath("$[?(@.slug == 'sop-size')].members").value(1));
        mockMvc.perform(get("/system/overview").header("Authorization", bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.platforms").isNumber());
    }

    @Test
    void switchingAServiceOffIsSeenByThePlatformAndLogged() throws Exception {
        String boss = platform("sop-svc");
        mockMvc.perform(put("/system/platforms/sop-svc/services/NEXXPAY").header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("enabled", false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nexxpayEnabled").value(false));
        mockMvc.perform(get("/sop-svc/services").header("Authorization", bearer(boss)))
                .andExpect(jsonPath("$.nexxpayEnabled").value(false))
                .andExpect(jsonPath("$.nexxnotifyEnabled").value(true));
        assertThat(jdbc.queryForObject("""
                select count(*) from log_entries where event_type = 'SYSTEM_SERVICE_CHANGED'
                  and platform_id = (select id from platforms where slug = 'sop-svc')""", Long.class)).isEqualTo(1L);
        // A platform super user cannot switch services: that is the owner's call.
        mockMvc.perform(put("/system/platforms/sop-svc/services/NEXXPAY").header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("enabled", true))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void platformsTurnOnlyTheChannelsTheOwnerAllows() throws Exception {
        String boss = platform("sop-chan");
        Long platformId = platforms.findBySlug("sop-chan").orElseThrow().getId();
        mockMvc.perform(put("/system/platforms/sop-chan/notify-channels/SMS").header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("allowed", false))))
                .andExpect(status().isOk());
        assertThat(policy.channelUsable(platformId, NotifyChannel.SMS)).isFalse();

        platformChannel(boss, "sop-chan", "SMS", true).andExpect(status().isForbidden());
        platformChannel(boss, "sop-chan", "EMAIL", false).andExpect(status().isOk())
                .andExpect(jsonPath("$.notifyChannels[?(@.channel == 'EMAIL')].usable").value(false));
        assertThat(policy.channelUsable(platformId, NotifyChannel.EMAIL)).isFalse();
        platformChannel(boss, "sop-chan", "EMAIL", true).andExpect(status().isOk());
        assertThat(policy.channelUsable(platformId, NotifyChannel.EMAIL)).isTrue();

        // NexxNotify off for the platform closes every channel.
        mockMvc.perform(put("/system/platforms/sop-chan/services/NEXXNOTIFY").header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("enabled", false))))
                .andExpect(status().isOk());
        assertThat(policy.channelUsable(platformId, NotifyChannel.EMAIL)).isFalse();
    }

    @Test
    void platformsCanNoLongerChangeTheSharedNexxnotifySetup() throws Exception {
        String boss = platform("sop-old");
        mockMvc.perform(get("/sop-old/services/nexxnotify/admin/config").header("Authorization", bearer(boss)))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/sop-old/services/nexxnotify/admin/channels/email").header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("scope", "global", "enabled", false))))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/system/services/nexxnotify/config").header("Authorization", bearer(boss)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void anUnreachableNexxnotifySaysSo() throws Exception {
        // The test configuration points at a host that does not exist.
        mockMvc.perform(get("/system/services/nexxnotify/config").header("Authorization", bearer(owner)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("NexxNotify could not be reached"));
    }

    @Test
    void disablingAMemberSignsThemOutEverywhere() throws Exception {
        String boss = platform("sop-member");
        long userId = objectMapper.readTree(mockMvc.perform(get("/auth/me").header("Authorization", bearer(boss)))
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        mockMvc.perform(put("/system/platforms/sop-member/members/" + userId).header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("enabled", false))))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/auth/me").header("Authorization", bearer(boss))).andExpect(status().isUnauthorized());
        // A member of another platform cannot be reached through this one.
        mockMvc.perform(put("/system/platforms/sop-size-none/members/" + userId).header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("enabled", true))))
                .andExpect(status().isNotFound());
    }

    @Test
    void theOwnerDisablesClientsAndRotatesKeys() throws Exception {
        String boss = platform("sop-keys");
        long orgId = organisation(boss, "sop-keys", "sop-keys-org");
        mockMvc.perform(post("/sop-keys/organisations/" + orgId + "/clients").header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Backend", "type", "SERVER"))))
                .andExpect(status().isCreated());
        JsonNode org = detail("sop-keys").get("organisations").get(0);
        long clientId = org.get("clients").get(0).get("id").asLong();

        mockMvc.perform(put("/system/platforms/sop-keys/orgs/" + orgId + "/clients/" + clientId)
                        .header("Authorization", bearer(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("enabled", false))))
                .andExpect(status().isNoContent());
        assertThat(detail("sop-keys").get("organisations").get(0).get("clients").get(0).get("enabled").asBoolean())
                .isFalse();

        String before = activeKid("sop-keys", orgId, boss);
        mockMvc.perform(post("/system/platforms/sop-keys/orgs/" + orgId + "/rotate-key")
                        .header("Authorization", bearer(owner)))
                .andExpect(status().isNoContent());
        assertThat(activeKid("sop-keys", orgId, boss)).isNotEqualTo(before);
    }

    private JsonNode detail(String slug) throws Exception {
        return objectMapper.readTree(mockMvc.perform(get("/system/platforms/" + slug)
                .header("Authorization", bearer(owner))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private String activeKid(String slug, long orgId, String boss) throws Exception {
        for (JsonNode key : objectMapper.readTree(mockMvc.perform(get("/" + slug + "/organisations/" + orgId + "/keys")
                .header("Authorization", bearer(boss))).andReturn().getResponse().getContentAsString())) {
            if (key.get("active").asBoolean()) {
                return key.get("kid").asString();
            }
        }
        return null;
    }

    private ResultActions platformChannel(String boss, String slug, String channel, boolean enabled) throws Exception {
        return mockMvc.perform(put("/" + slug + "/services/nexxnotify/channels/" + channel)
                .header("Authorization", bearer(boss)).contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("enabled", enabled))));
    }

    private String platform(String slug) throws Exception {
        return PlatformSignup.accessToken(objectMapper, PlatformSignup.register(mockMvc, objectMapper, Map.of(
                "firstName", "F", "lastName", "L", "email", slug + "@nexx.io", "password", "password1",
                "platformName", "Platform " + slug, "platformSlug", slug)).andExpect(status().isCreated()).andReturn());
    }

    private long organisation(String boss, String slug, String orgSlug) throws Exception {
        return objectMapper.readTree(mockMvc.perform(post("/" + slug + "/organisations")
                        .header("Authorization", bearer(boss)).contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", orgSlug, "slug", orgSlug))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }
}

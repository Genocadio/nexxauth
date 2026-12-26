package com.nexxserve.nexxauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nexxserve.nexxauth.entity.SystemOwner;
import com.nexxserve.nexxauth.repository.SystemOwnerRepository;
import com.nexxserve.nexxauth.security.system.SystemOwnerProperties;
import com.nexxserve.nexxauth.security.web.CorsProperties;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.system.SystemOwnerBootstrap;
import com.nexxserve.nexxauth.service.system.SystemOwnerSetupTokens;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class SystemOwnerResetIntegrationTest {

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
    @Autowired
    private CorsProperties cors;
    @Autowired
    private AuthAuditService audit;

    /** One server start with the owner email and reset time set. */
    private void start(String email, String resetAt) {
        var properties = new SystemOwnerProperties(email, null, null, resetAt);
        new SystemOwnerBootstrap(properties, owners, setupTokens, cors, audit).run(new DefaultApplicationArguments());
    }

    private SystemOwner owner(String email) {
        return owners.findByEmail(email).orElseThrow();
    }

    @Test
    void aResetClearsTheForgottenPasswordEndsSessionsAndIssuesASetupLinkOnce() throws Exception {
        String email = "forgetful.owner@nexx.io";
        String oldSession = SystemOwnerAccess.signIn(mockMvc, objectMapper, owners, encoder, email);
        Instant requested = Instant.now();

        start(email, requested.toString());

        assertThat(owner(email).hasPassword()).isFalse();
        assertThat(owner(email).getSetupTokenHash()).isNotNull();
        mockMvc.perform(get("/system/me").header("Authorization", "Bearer " + oldSession))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/system/sign-in").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", SystemOwnerAccess.PASSWORD))))
                .andExpect(status().isUnauthorized());

        // The owner opens the link and chooses a new password.
        SystemOwner pending = owner(email);
        String token = setupTokens.issue(pending, Instant.now());
        owners.save(pending);
        mockMvc.perform(post("/system/setup").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", token, "password", "the-new-password-1"))))
                .andExpect(status().isOk());

        // Later restarts with the same setting leave the new password alone.
        String newHash = owner(email).getPasswordHash();
        start(email, requested.toString());
        assertThat(owner(email).getPasswordHash()).isEqualTo(newHash);
    }

    @Test
    void aFutureOrUnreadableResetTimeChangesNothing() throws Exception {
        String email = "careful.owner@nexx.io";
        SystemOwnerAccess.signIn(mockMvc, objectMapper, owners, encoder, email);
        String hash = owner(email).getPasswordHash();

        start(email, Instant.now().plusSeconds(3600).toString());
        start(email, "yesterday");

        assertThat(owner(email).getPasswordHash()).isEqualTo(hash);
    }
}

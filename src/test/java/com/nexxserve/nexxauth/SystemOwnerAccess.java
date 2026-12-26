package com.nexxserve.nexxauth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nexxserve.nexxauth.entity.SystemOwner;
import com.nexxserve.nexxauth.repository.SystemOwnerRepository;
import java.time.Instant;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

/** Test helper: a system owner with a known password, signed in. */
final class SystemOwnerAccess {

    static final String PASSWORD = "owner-password-1";

    private SystemOwnerAccess() {
    }

    /** Creates {@code email} as an owner with {@link #PASSWORD} (if missing) and returns an access token. */
    static String signIn(MockMvc mockMvc, ObjectMapper objectMapper, SystemOwnerRepository owners,
                         PasswordEncoder encoder, String email) throws Exception {
        if (owners.findByEmail(email).isEmpty()) {
            SystemOwner owner = new SystemOwner(email);
            owner.setPasswordHash(encoder.encode(PASSWORD));
            owner.setPasswordChangedAt(Instant.now());
            owners.save(owner);
        }
        String body = mockMvc.perform(post("/system/sign-in").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("accessToken").asString();
    }
}

package com.nexxserve.nexxauth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import java.util.HashMap;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PlatformSlugIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void omittedSlugIsDerivedFromName() throws Exception {
        createPlatform("derived@nexx.io", "The Big Company!", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value("the-big-company"));
    }

    @Test
    void explicitSlugIsUsedAsIs() throws Exception {
        createPlatform("explicit@nexx.io", "Custom Name", "my-custom-slug")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value("my-custom-slug"));
    }

    @Test
    void takenExplicitSlugIsRejectedWith409() throws Exception {
        createPlatform("taken@nexx.io", "Taken Name", "shared-slug").andExpect(status().isCreated());

        // Second platform asking for the same explicit slug is rejected, never renamed.
        createPlatform("taken2@nexx.io", "Other Name", "shared-slug").andExpect(status().isConflict());
    }

    @Test
    void duplicateNameGetsUniqueAutoSlug() throws Exception {
        createPlatform("dupname@nexx.io", "Same Name", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value("same-name"));

        // Same name again: the auto-derived slug is deduped, not rejected.
        createPlatform("dupname2@nexx.io", "Same Name", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value("same-name-2"));
    }

    @Test
    void rootApiPathsCannotBePlatformSlugs() throws Exception {
        createPlatform("reserved@nexx.io", "Auth", "auth").andExpect(status().isConflict());
        createPlatform("reserved2@nexx.io", "Platforms", "platforms").andExpect(status().isConflict());
        // A derived slug skips them instead.
        createPlatform("reserved3@nexx.io", "Invitations", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value("invitations-2"));
    }

    /** Signs up {@code email} and creates a platform as that account. */
    private ResultActions createPlatform(String email, String name, String slug) throws Exception {
        String token = PlatformSignup.accessToken(objectMapper, PlatformSignup.register(mockMvc, objectMapper,
                        Map.of("firstName", "A", "lastName", "B", "email", email, "password", "password1"))
                .andExpect(status().isCreated())
                .andReturn());
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        if (slug != null) body.put("slug", slug);
        return mockMvc.perform(post("/platforms")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }
}

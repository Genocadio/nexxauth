package com.nexxserve.nexxauth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * The console generates its API types from {@code web/openapi.json}, a committed copy of
 * this service's OpenAPI description. This test fails when the two differ, so a contract
 * change cannot reach the console unnoticed. Refresh the copy with
 * {@code UPDATE_OPENAPI=true ./gradlew test --tests OpenApiSnapshotTest}, then run
 * {@code bun run generate:api} in {@code web/}.
 */
@SpringBootTest
@AutoConfigureMockMvc
class OpenApiSnapshotTest {

    private static final Path SNAPSHOT = Path.of("web", "openapi.json");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void theConsoleCopyOfTheSpecIsCurrent() throws Exception {
        String body = mockMvc.perform(get("/v3/api-docs")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        JsonNode live = objectMapper.readTree(body);

        if ("true".equals(System.getenv("UPDATE_OPENAPI"))) {
            String pretty = objectMapper.writer().with(SerializationFeature.INDENT_OUTPUT).writeValueAsString(live);
            Files.writeString(SNAPSHOT, pretty + "\n", StandardCharsets.UTF_8);
        }

        assertThat(SNAPSHOT).as("web/openapi.json is missing; see this test's javadoc").exists();
        JsonNode committed = objectMapper.readTree(Files.readString(SNAPSHOT, StandardCharsets.UTF_8));
        assertThat(committed)
                .as("web/openapi.json is out of date; see this test's javadoc to refresh it")
                .isEqualTo(live);
    }
}

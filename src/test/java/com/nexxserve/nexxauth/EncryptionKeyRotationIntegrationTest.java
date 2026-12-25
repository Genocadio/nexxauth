package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.entity.OrganisationSigningKey;
import com.nexxserve.nexxauth.repository.OrganisationSigningKeyRepository;
import com.nexxserve.nexxauth.security.jwt.ResealBatch;
import com.nexxserve.nexxauth.security.jwt.SigningKeyCipher;
import com.nexxserve.nexxauth.service.maintenance.EncryptionKeyRotation;
import com.nexxserve.nexxauth.service.organisation.OrgKeyService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Stored signing keys not sealed with the current key are resealed, and still sign. */
@SpringBootTest
@AutoConfigureMockMvc
class EncryptionKeyRotationIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganisationSigningKeyRepository keys;

    @Autowired
    private OrgKeyService orgKeyService;

    @Autowired
    private SigningKeyCipher cipher;

    @Test
    void staleSigningKeysAreResealedWithTheCurrentKey() throws Exception {
        String boss = PlatformSignup.accessToken(objectMapper, PlatformSignup.register(mockMvc, objectMapper, Map.of(
                        "firstName", "F", "lastName", "L", "email", "rotate@nexx.io", "password", "password1",
                        "platformName", "Rotate", "platformSlug", "rotate"))
                .andExpect(status().isCreated()).andReturn());
        long orgId = objectMapper.readTree(mockMvc.perform(post("/rotate/organisations")
                        .header("Authorization", "Bearer " + boss)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Rotate", "slug", "rotate-org"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();

        OrganisationSigningKey key = keys.findByOrganisationIdOrderByCreatedAtAsc(orgId).getFirst();
        String current = key.getPrivateKey();
        // As written before key ids existed.
        key.setPrivateKey("enc:v1:" + current.substring(current.indexOf(':', "enc:v2:".length()) + 1));
        keys.save(key);

        // Small pages, to cover paging past the first one.
        assertThat(EncryptionKeyRotation.resealAll(orgKeyService::resealPrivateKeys)).isGreaterThanOrEqualTo(1);
        // A second pass, one key per page, visits every key and finds nothing left to do.
        int pages = 0;
        ResealBatch batch;
        do {
            batch = orgKeyService.resealPrivateKeys(pages++, 1);
            assertThat(batch.resealed()).isZero();
        } while (batch.more());
        assertThat((long) pages).isEqualTo(keys.count());
        OrganisationSigningKey resealed = keys.findById(key.getId()).orElseThrow();
        assertThat(cipher.isCurrent(resealed.getPrivateKey())).isTrue();
        assertThat(orgKeyService.privateKeyOf(resealed)).isNotNull();
    }
}

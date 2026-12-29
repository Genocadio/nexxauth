package com.nexxserve.nexxauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.repository.NexxpayProviderAccountRepository;
import com.nexxserve.nexxauth.repository.SystemOwnerRepository;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

/**
 * The system owner sets NexxPay up in the console: which methods platforms
 * may use, and NexxPay's own provider keys, asked for as the provider
 * describes them. Secret keys are never returned.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SystemNexxpayIntegrationTest {

    private static final String API_USER = "0b9f5c2e-6f0a-4f43-9d2b-1d9a1c7c2a11";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private SystemOwnerRepository owners;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private NexxpayProviderAccountRepository accounts;

    private String owner;

    @BeforeEach
    void signIn() throws Exception {
        owner = SystemOwnerAccess.signIn(mockMvc, objectMapper, owners, encoder, "pay.owner@nexx.io");
    }

    @Test
    void theOwnerSeesEachMethodWithTheKeysItsProviderNeeds() throws Exception {
        mockMvc.perform(get("/system/services/nexxpay/config").header("Authorization", "Bearer " + owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sandbox").value(true))
                .andExpect(jsonPath("$.methods[0].method").value("MOMO"))
                .andExpect(jsonPath("$.methods[0].provider.name").value("MTN MoMo"))
                .andExpect(jsonPath("$.methods[0].provider.fields[0].key").value("baseUrl"))
                .andExpect(jsonPath("$.methods[0].provider.fields[0].options[0]")
                        .value("https://sandbox.momodeveloper.mtn.com"))
                // No provider for cards yet: nothing to set.
                .andExpect(jsonPath("$.methods[2].method").value("CARD"))
                .andExpect(jsonPath("$.methods[2].provider").doesNotExist());
    }

    @Test
    void keysAreCheckedSealedAndSecretsNeverShown() throws Exception {
        keys(Map.of("apiKey", "k")).andExpect(status().isBadRequest());
        keys(Map.of("subscriptionKey", "subs3cretkey0000", "apiUser", API_USER, "apiKey", "apis3cretkey0000",
                "nonsense", "x")).andExpect(status().isBadRequest());
        keys(Map.of("subscriptionKey", "subs3cretkey0000", "apiUser", API_USER, "apiKey", "apis3cretkey0000"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("s3cret"))))
                .andExpect(jsonPath("$.keys[?(@.key == 'apiKey')].set").value(true))
                .andExpect(jsonPath("$.keys[?(@.key == 'targetEnvironment')].value").value("sandbox"))
                .andExpect(jsonPath("$.keysUpdatedAt").isNotEmpty());
        assertThat(accounts.findByMethod(PaymentMethod.MOMO).orElseThrow().getCredentialsCiphertext())
                .doesNotContain("s3cret");

        // A blank secret keeps the saved one; a visible field can change alone.
        keys(Map.of("apiKey", "", "targetEnvironment", "mtnrwanda"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[?(@.key == 'apiKey')].set").value(true))
                .andExpect(jsonPath("$.keys[?(@.key == 'targetEnvironment')].value").value("mtnrwanda"));

        // What a copy from MTN's portal can carry unseen is dropped; a key with a space
        // inside is refused with its name. The API user and key are any visible text.
        keys(Map.of("apiUser", "\u200B" + API_USER + "\u00A0", "apiKey", "key with space"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("API key")));
        keys(Map.of("apiUser", "prod_user.01", "apiKey", "Key-with_dash.0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[?(@.key == 'apiUser')].value").value("prod_user.01"));
        keys(Map.of("apiUser", "\u200B" + API_USER + "\u00A0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[?(@.key == 'apiUser')].value").value(API_USER));

        mockMvc.perform(delete("/system/services/nexxpay/methods/MOMO/keys")
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[?(@.key == 'apiKey')].set").value(false));
        // Testing without keys says so, without calling MTN.
        mockMvc.perform(post("/system/services/nexxpay/methods/MOMO/keys/test")
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(false));
    }

    @Test
    void offeringAMethodIsTheOwnersSwitch() throws Exception {
        offer("MOMO", false).andExpect(status().isOk()).andExpect(jsonPath("$.live").value(false));
        offer("MOMO", true).andExpect(status().isOk())
                .andExpect(jsonPath("$.offered").value(true))
                .andExpect(jsonPath("$.live").value(true))
                .andExpect(jsonPath("$.ready").value(true)); // sandbox: nothing is called
        mockMvc.perform(put("/system/services/nexxpay/methods/CARD/keys")
                        .header("Authorization", "Bearer " + owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("credentials", Map.of("a", "b")))))
                .andExpect(status().isConflict());
    }

    @Test
    void onlyTheSystemOwnerReachesIt() throws Exception {
        mockMvc.perform(get("/system/services/nexxpay/config")).andExpect(status().isUnauthorized());
    }

    private ResultActions keys(Map<String, String> values) throws Exception {
        return mockMvc.perform(put("/system/services/nexxpay/methods/MOMO/keys")
                .header("Authorization", "Bearer " + owner)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("credentials", values))));
    }

    private ResultActions offer(String method, boolean enabled) throws Exception {
        return mockMvc.perform(put("/system/services/nexxpay/methods/" + method)
                .header("Authorization", "Bearer " + owner)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("enabled", enabled))));
    }
}

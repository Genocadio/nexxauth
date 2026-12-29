package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.nexxserve.nexxauth.service.notify.NexxnotifyClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Identifier-first sign-in: {@code /auth/identify} says how an identifier can
 * sign in (and answers an unknown one like a known one), and every code a
 * sign-in sends goes back through {@code /auth/login/code}. The emails say
 * what each code is for.
 */
@SpringBootTest
@AutoConfigureMockMvc
class OrgIdentifyIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private com.nexxserve.nexxauth.repository.OrganisationUserRepository userRepository;

    @Autowired
    private com.nexxserve.nexxauth.service.verification.VerificationProperties verificationProperties;

    @MockitoBean
    private NexxnotifyClient nexxnotifyClient;

    /** Every channel sends (a mock's forOrganisation answers an empty map: no blocks). */
    @MockitoBean
    private com.nexxserve.nexxauth.service.notify.NotifyChannelAvailability channelAvailability;

    @BeforeEach
    void resetMock() {
        clearInvocations(nexxnotifyClient);
        when(nexxnotifyClient.isConfigured()).thenReturn(true);
    }

    @Test
    void anIdentifierSaysHowItSignsInThenACodeSignsItIn() throws Exception {
        Org org = org("id1", "idfirst-org");
        enable(org, Map.of("otpLoginEnabled", true, "emailVerificationEnabled", false));
        registerUser(org, "ida", "ida@example.com");

        JsonNode known = json(identify(org, "ida@example.com")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.identifierType").value("EMAIL"))
                .andExpect(jsonPath("$.methods[0].type").value("PASSWORD"))
                .andExpect(jsonPath("$.methods[1].type").value("CODE"))
                .andExpect(jsonPath("$.methods[1].channel").value("EMAIL"))
                .andExpect(jsonPath("$.twoStep").doesNotExist()));
        // Nobody has this address: the answer is the same.
        assertThat(json(identify(org, "nobody@example.com").andExpect(status().isOk()))).isEqualTo(known);
        // A username cannot get a code: the code goes to what was typed.
        identify(org, "ida")
                .andExpect(jsonPath("$.identifierType").value("USERNAME"))
                .andExpect(jsonPath("$.methods.length()").value(1))
                .andExpect(jsonPath("$.methods[0].type").value("PASSWORD"));

        // The account's own rule (an admin set "codes only") is what login enforces, so identify says it too.
        setLoginMethod(org, "ida", "OTP");
        identify(org, "ida@example.com")
                .andExpect(jsonPath("$.methods.length()").value(1))
                .andExpect(jsonPath("$.methods[0].type").value("CODE"));
        setLoginMethod(org, "ida", "PASSWORD_OR_OTP");

        JsonNode sent = json(mockMvc.perform(post(org.auth() + "/login")
                        .header("X-Client-Id", org.client())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("identifier", "ida@example.com", "authType", "CODE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTION_REQUIRED"))
                .andExpect(jsonPath("$.steps[0].start.path").value(org.auth() + "/login/code")));
        Map<String, Object> email = sentVariables();
        assertThat(email.get("purpose")).isEqualTo("SIGN_IN");
        assertThat((String) email.get("subject")).contains("sign-in code");
        assertThat((String) email.get("action_html")).contains((String) email.get("code"));
        String token = sent.get("actionToken").asString();

        // The code endpoint needs the token of the response that sent the code.
        code(org, null, (String) email.get("code")).andExpect(status().isBadRequest());
        code(org, token, "000000").andExpect(status().isUnauthorized());
        code(org, token, (String) email.get("code"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTHENTICATED"))
                .andExpect(jsonPath("$.refreshToken").isNotEmpty());
    }

    @Test
    void aTwoStepCodeGoesThroughTheSameEndpointAndSaysWhatItIs() throws Exception {
        Org org = org("id2", "idtwostep-org");
        enable(org, Map.of("twoFactorEnabled", true, "emailVerificationEnabled", false));
        registerUser(org, "tess", "tess@example.com");

        // Identify says nothing of the second step: the login does.
        identify(org, "tess")
                .andExpect(jsonPath("$.methods[0].type").value("PASSWORD"))
                .andExpect(jsonPath("$.twoStep").doesNotExist());

        JsonNode challenge = json(mockMvc.perform(post(org.auth() + "/login")
                        .header("X-Client-Id", org.client())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("identifier", "tess", "password", "passw0rd1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTION_REQUIRED"))
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.steps[0].action").value("OTP_NEEDED"))
                .andExpect(jsonPath("$.steps[0].reason").value("SIGN_IN_CODE"))
                .andExpect(jsonPath("$.steps[0].start.path").value(org.auth() + "/login/code")));
        Map<String, Object> email = sentVariables();
        assertThat(email.get("purpose")).isEqualTo("TWO_STEP");
        assertThat((String) email.get("intro")).contains("password was just entered");

        code(org, challenge.get("actionToken").asString(), (String) email.get("code"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTHENTICATED"));
    }

    @Test
    void aNewCodeReplacesTheOldOneForBothKindsOfSignIn() throws Exception {
        Org org = org("id3", "idresend-org");
        enable(org, Map.of("otpLoginEnabled", true, "twoFactorEnabled", true, "emailVerificationEnabled", false));
        registerUser(org, "rosa", "rosa@example.com");
        // Signing in by code drops a password nobody has proved (see claimByAddressOwner):
        // the two-step half uses another account.
        registerUser(org, "tom", "tom@example.com");

        // Passwordless.
        String token = json(mockMvc.perform(post(org.auth() + "/login")
                        .header("X-Client-Id", org.client())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("identifier", "rosa@example.com", "authType", "CODE"))))
                .andExpect(status().isOk())).get("actionToken").asString();
        String first = (String) sentVariables().get("code");
        clearInvocations(nexxnotifyClient);
        resend(org, token).andExpect(status().isBadRequest()); // the wait between two codes
        resend(org, null).andExpect(status().isBadRequest());
        java.time.Duration wait = verificationProperties.getResendInterval();
        verificationProperties.setResendInterval(java.time.Duration.ZERO);
        try {
            String newToken = json(resend(org, token)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.steps[0].action").value("OTP_NEEDED"))).get("actionToken").asString();
            String second = (String) sentVariables().get("code");
            // The old token and code no longer sign in.
            code(org, token, first).andExpect(status().is4xxClientError());
            code(org, newToken, second).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("AUTHENTICATED"));

            // Two-step after a password.
            clearInvocations(nexxnotifyClient);
            String challenge = json(mockMvc.perform(post(org.auth() + "/login")
                            .header("X-Client-Id", org.client())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("identifier", "tom", "password", "passw0rd1"))))
                    .andExpect(jsonPath("$.status").value("ACTION_REQUIRED"))).get("actionToken").asString();
            String twoStep = (String) sentVariables().get("code");
            clearInvocations(nexxnotifyClient);
            String again = json(resend(org, challenge).andExpect(status().isOk())).get("actionToken").asString();
            Map<String, Object> resent = sentVariables();
            assertThat(resent.get("purpose")).isEqualTo("TWO_STEP");
            code(org, again, twoStep).andExpect(status().isUnauthorized());
            code(org, again, (String) resent.get("code")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("AUTHENTICATED"));
        } finally {
            verificationProperties.setResendInterval(wait);
        }
    }

    @Test
    void aCodeIsNotSentWhereItCouldNotSignIn() throws Exception {
        Org org = org("id4", "idnocode-org");
        // Code sign-in is off: nothing is sent.
        mockMvc.perform(post(org.auth() + "/login")
                        .header("X-Client-Id", org.client())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("identifier", "x@example.com", "authType", "CODE"))))
                .andExpect(status().isBadRequest());
        verify(nexxnotifyClient, never()).sendForOrganisation(any(), any(), any(), anyString(), any());
    }

    // --- helpers ---

    private record Org(long id, String platform, String boss, String client) {
        String auth() {
            return platform + "/auth";
        }
    }

    private Org org(String slug, String orgSlug) throws Exception {
        String platform = "/" + slug;
        MvcResult signup = PlatformSignup.register(mockMvc, objectMapper, Map.of(
                        "firstName", "F", "lastName", "L", "email", slug + "-boss@nexx.io", "password", "password1",
                        "platformName", "Identify Platform", "platformSlug", slug))
                .andExpect(status().isCreated()).andReturn();
        String boss = json(signup).get("accessToken").asString();
        long id = json(mockMvc.perform(post(platform + "/organisations")
                        .header("Authorization", "Bearer " + boss)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Identify Org", "slug", orgSlug))))
                .andExpect(status().isCreated())).get("id").asLong();
        mockMvc.perform(patch(platform + "/organisations/" + id)
                        .header("Authorization", "Bearer " + boss)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("emailCanLogin", true, "emailRequired", true))))
                .andExpect(status().isOk());
        String client = json(mockMvc.perform(post(platform + "/organisations/" + id + "/clients")
                        .header("Authorization", "Bearer " + boss)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "App", "type", "WEB"))))
                .andExpect(status().isCreated())).get("clientKey").asString();
        return new Org(id, platform, boss, client);
    }

    private void enable(Org org, Map<String, Object> flags) throws Exception {
        mockMvc.perform(patch(org.platform() + "/organisations/" + org.id() + "/auth-config")
                        .header("Authorization", "Bearer " + org.boss())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(flags)))
                .andExpect(status().isOk());
    }

    private void registerUser(Org org, String username, String email) throws Exception {
        mockMvc.perform(post(org.auth() + "/register")
                        .header("X-Client-Id", org.client())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", username, "email", email, "password", "passw0rd1",
                                "firstName", "I", "lastName", "D"))))
                .andExpect(status().isCreated());
        clearInvocations(nexxnotifyClient);
    }

    private void setLoginMethod(Org org, String username, String method) throws Exception {
        long userId = userRepository.findAll().stream()
                .filter(u -> username.equals(u.getUsername()) && u.getOrganisation().getId() == org.id())
                .findFirst().orElseThrow().getId();
        mockMvc.perform(patch(org.platform() + "/organisations/" + org.id() + "/users/" + userId)
                        .header("Authorization", "Bearer " + org.boss())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("loginMethod", method))))
                .andExpect(status().isOk());
    }

    private ResultActions resend(Org org, String token) throws Exception {
        var request = post(org.auth() + "/login/code/resend").header("X-Client-Id", org.client());
        return mockMvc.perform(token == null ? request : request.header("Authorization", "Bearer " + token));
    }

    private ResultActions identify(Org org, String identifier) throws Exception {
        return mockMvc.perform(post(org.auth() + "/identify")
                .header("X-Client-Id", org.client())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("identifier", identifier))));
    }

    private ResultActions code(Org org, String token, String code) throws Exception {
        var request = post(org.auth() + "/login/code")
                .header("X-Client-Id", org.client())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("code", code)));
        return mockMvc.perform(token == null ? request : request.header("Authorization", "Bearer " + token));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> sentVariables() {
        ArgumentCaptor<Map<String, Object>> variables = ArgumentCaptor.forClass(Map.class);
        verify(nexxnotifyClient).sendForOrganisation(any(), eq(VerificationDelivery.OTP),
                any(VerificationChannel.class), anyString(), variables.capture());
        return variables.getValue();
    }

    private JsonNode json(ResultActions result) throws Exception {
        return json(result.andReturn());
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }
}

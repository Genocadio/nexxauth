package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.repository.PlatformUserRepository;
import com.nexxserve.nexxauth.service.notify.NexxnotifyClient;
import com.nexxserve.nexxauth.service.notify.NotifyChannelAvailability;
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
import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Console accounts while NexxNotify can send email: a sign-up or a sign-in of
 * an account that has not proved its email gets a code instead of a session,
 * and a forgotten password is reset with an emailed code. (With email off,
 * which every other test runs with, sessions are issued straight away.)
 *
 * <p>NexxNotify is mocked; the code it is asked to send is captured and typed
 * back as the account's owner would.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PlatformEmailCodesIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PlatformUserRepository platformUsers;

    @Autowired
    private com.nexxserve.nexxauth.repository.LogEntryRepository logEntries;

    @MockitoBean
    private NexxnotifyClient nexxnotify;

    @MockitoBean
    private NotifyChannelAvailability availability;

    @BeforeEach
    void emailCanSend() {
        clearInvocations(nexxnotify);
        when(nexxnotify.isConfigured()).thenReturn(true);
        when(availability.systemCanSend(NotifyChannel.EMAIL)).thenReturn(true);
    }

    @Test
    void optionsOfferVerificationAndReset() throws Exception {
        mockMvc.perform(get("/auth/options"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emailVerification").value(true))
                .andExpect(jsonPath("$.passwordReset").value(true));
    }

    @Test
    void signUpWaitsForTheEmailedCode() throws Exception {
        String email = email();
        JsonNode pending = json(register(email).andExpect(status().isCreated()))
                .get("emailVerification");
        assertMissing(pending, false);
        String ticket = pending.get("ticket").asText();
        String code = sentCode(email, 1);

        mockMvc.perform(json(post("/auth/email-verification/verify"), Map.of("ticket", ticket, "code", wrong(code))))
                .andExpect(status().isBadRequest());
        String token = json(mockMvc.perform(json(post("/auth/email-verification/verify"),
                        Map.of("ticket", ticket, "code", code)))
                .andExpect(status().isOk())).get("accessToken").asText();
        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        // The code is spent, and a verified account signs in straight away.
        mockMvc.perform(json(post("/auth/email-verification/verify"), Map.of("ticket", ticket, "code", code)))
                .andExpect(status().isBadRequest());
        login(email, "password1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.emailVerification").doesNotExist());
    }

    @Test
    void anUnverifiedAccountMustVerifyAtSignIn() throws Exception {
        String email = email();
        register(email).andExpect(status().isCreated());
        login(email, "wrongpass1").andExpect(status().isUnauthorized());

        JsonNode signIn = json(login(email, "password1").andExpect(status().isOk()));
        assertMissing(signIn.get("emailVerification"), false);
        // Within the resend interval no new email goes out; the sign-in's
        // new ticket finishes the code already sent.
        String code = sentCode(email, 1);
        mockMvc.perform(json(post("/auth/email-verification/verify"),
                        Map.of("ticket", signIn.get("emailVerification").get("ticket").asText(), "code", code)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty());
    }

    @Test
    void fiveWrongCodesSpendTheCode() throws Exception {
        String email = email();
        String ticket = json(register(email)).get("emailVerification").get("ticket").asText();
        String code = sentCode(email, 1);
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(json(post("/auth/email-verification/verify"),
                    Map.of("ticket", ticket, "code", wrong(code)))).andExpect(status().isBadRequest());
        }
        mockMvc.perform(json(post("/auth/email-verification/verify"), Map.of("ticket", ticket, "code", code)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aForgottenPasswordIsResetWithTheEmailedCode() throws Exception {
        String email = email();
        String ticket = json(register(email)).get("emailVerification").get("ticket").asText();
        String refresh = json(mockMvc.perform(json(post("/auth/email-verification/verify"),
                Map.of("ticket", ticket, "code", sentCode(email, 1))))).get("refreshToken").asText();

        mockMvc.perform(json(post("/auth/password-reset/request"), Map.of("email", email)))
                .andExpect(status().isAccepted());
        String code = sentCode(email, 2);

        mockMvc.perform(json(post("/auth/password-reset/confirm"),
                        Map.of("email", email, "code", wrong(code), "newPassword", "newpassword2")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(json(post("/auth/password-reset/confirm"),
                        Map.of("email", email, "code", code, "newPassword", "newpassword2")))
                .andExpect(status().isNoContent());

        login(email, "password1").andExpect(status().isUnauthorized());
        login(email, "newpassword2").andExpect(status().isOk()).andExpect(jsonPath("$.accessToken").isNotEmpty());
        // Every earlier session ended with the reset.
        mockMvc.perform(json(post("/auth/refresh"), Map.of("refreshToken", refresh)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aSessionCannotRefreshPastAnUnprovedEmail() throws Exception {
        String email = email();
        String ticket = json(register(email)).get("emailVerification").get("ticket").asText();
        String refresh = json(mockMvc.perform(json(post("/auth/email-verification/verify"),
                Map.of("ticket", ticket, "code", sentCode(email, 1))))).get("refreshToken").asText();
        // A verified session refreshes.
        String rotated = json(mockMvc.perform(json(post("/auth/refresh"), Map.of("refreshToken", refresh)))
                .andExpect(status().isOk())).get("refreshToken").asText();

        // An account from before email verification, signed in then: its
        // session ends at the next refresh, and signing in sends the code.
        var user = platformUsers.findByEmail(email).orElseThrow();
        user.setEmailVerifiedAt(null);
        platformUsers.save(user);
        mockMvc.perform(json(post("/auth/refresh"), Map.of("refreshToken", rotated)))
                .andExpect(status().isUnauthorized());
        login(email, "password1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.emailVerification.ticket").isNotEmpty());
    }

    @Test
    void aConsoleSessionRefreshedFromANewIpIsLogged() throws Exception {
        String email = email();
        String ticket = json(register(email)).get("emailVerification").get("ticket").asText();
        String refresh = json(mockMvc.perform(json(post("/auth/email-verification/verify"),
                Map.of("ticket", ticket, "code", sentCode(email, 1))))).get("refreshToken").asText();

        mockMvc.perform(json(post("/auth/refresh"), Map.of("refreshToken", refresh))
                        .with(r -> { r.setRemoteAddr("198.51.100.8"); return r; }))
                .andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertTrue(logEntries.findAll().stream().anyMatch(e ->
                "PLATFORM_REFRESH_IP_CHANGED".equals(e.getEventType()) && email.equals(e.getActor())
                        && e.getDetail() != null && e.getDetail().contains("to=198.51.100.8")));
    }

    @Test
    void twoStepSignInAsksForAnEmailedCodeAtEverySignIn() throws Exception {
        String email = email();
        String ticket = json(register(email)).get("emailVerification").get("ticket").asText();
        String access = json(mockMvc.perform(json(post("/auth/email-verification/verify"),
                Map.of("ticket", ticket, "code", sentCode(email, 1))))).get("accessToken").asText();

        // Turning it on takes the current password.
        mockMvc.perform(json(put("/auth/me/two-factor"), Map.of("enabled", true, "currentPassword", "wrongpass1"))
                        .header("Authorization", "Bearer " + access))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(json(put("/auth/me/two-factor"), Map.of("enabled", true, "currentPassword", "password1"))
                        .header("Authorization", "Bearer " + access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.twoFactorEnabled").value(true));

        // The password alone no longer signs in: a code is emailed, and it finishes the sign-in.
        JsonNode signIn = json(login(email, "password1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.emailVerification.reason").value("SIGN_IN_CODE")));
        String code = sentCode(email, 2);
        mockMvc.perform(json(post("/auth/email-verification/verify"), Map.of(
                        "ticket", signIn.get("emailVerification").get("ticket").asText(), "code", wrong(code))))
                .andExpect(status().isBadRequest());
        String again = json(mockMvc.perform(json(post("/auth/email-verification/verify"), Map.of(
                        "ticket", signIn.get("emailVerification").get("ticket").asText(), "code", code)))
                .andExpect(status().isOk())).get("accessToken").asText();

        // Turned off, the password signs in straight away again.
        mockMvc.perform(json(put("/auth/me/two-factor"), Map.of("enabled", false, "currentPassword", "password1"))
                        .header("Authorization", "Bearer " + again))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.twoFactorEnabled").value(false));
        login(email, "password1").andExpect(status().isOk()).andExpect(jsonPath("$.accessToken").isNotEmpty());
    }

    @Test
    void aResetForAnUnknownEmailLooksTheSameAndSendsNothing() throws Exception {
        mockMvc.perform(json(post("/auth/password-reset/request"), Map.of("email", email())))
                .andExpect(status().isAccepted());
        verify(nexxnotify, never()).sendForPlatformUser(anyString(), anyString());
    }

    // --- helpers -------------------------------------------------------------

    private ResultActions register(String email) throws Exception {
        return mockMvc.perform(json(post("/auth/register"), Map.of("firstName", "Ada", "lastName", "Lovelace",
                "email", email, "password", "password1")));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(json(post("/auth/login"), Map.of("email", email, "password", password)));
    }

    /** The last code emailed to {@code email}, after {@code sends} emails to it in all. */
    private String sentCode(String email, int sends) {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(nexxnotify, times(sends)).sendForPlatformUser(eq(email), code.capture());
        return code.getValue();
    }

    private static void assertMissing(JsonNode pending, boolean missing) {
        if ((pending == null || pending.isNull()) != missing) {
            throw new AssertionError("emailVerification " + (missing ? "present" : "missing") + ": " + pending);
        }
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "111111" : "000000";
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder json(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, Map<String, ?> body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
    }

    private JsonNode json(ResultActions result) throws Exception {
        MvcResult done = result.andReturn();
        return objectMapper.readTree(done.getResponse().getContentAsString());
    }

    private static String email() {
        return "console-" + SEQ.incrementAndGet() + "-" + System.nanoTime() + "@example.com";
    }
}

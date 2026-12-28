package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.TestTenants.Tenant;
import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.entity.NotifyChannelBlock;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.service.notify.NexxnotifyClient;
import com.nexxserve.nexxauth.service.notify.NotifyChannelAvailability;
import com.nexxserve.nexxauth.service.webhook.WebhookOutbox;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The structured {@code steps} of organisation sign-ins: how strongly each is
 * asked (required, required from a deadline, recommended), that a required
 * verification never locks out a user whose channel cannot send, that changing
 * a temporary password continues the sign-in, hiding a recommendation, and the
 * public sign-in options.
 *
 * <p>Channel availability is mocked: its default (an empty map) means every
 * channel sends; a test names the channels that do not.
 */
@SpringBootTest
@AutoConfigureMockMvc
class OrgAuthStepsIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final String PASSWORD = "passw0rd-steps";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private OrganisationUserRepository users;
    @Autowired
    private TransactionTemplate transactions;

    @MockitoBean
    private NexxnotifyClient nexxnotifyClient;
    @MockitoBean
    private NotifyChannelAvailability availability;
    @MockitoBean
    private WebhookOutbox outbox;

    @BeforeEach
    void notificationsAreWired() {
        when(nexxnotifyClient.isConfigured()).thenReturn(true);
        when(nexxnotifyClient.isAvailable()).thenReturn(true);
    }

    @Test
    void aRequiredVerificationGatesSignUpOnlyWhileItsChannelCanSend() throws Exception {
        Tenant tenant = tenant();
        String client = clientKey(tenant);
        authConfig(tenant, Map.of("requireEmailVerificationOnRegister", true));

        register(tenant, client, "can-send")
                .andExpect(jsonPath("$.status").value("ACTION_REQUIRED"))
                .andExpect(jsonPath("$.actions[0]").value("VERIFY_EMAIL"))
                .andExpect(jsonPath("$.steps[0].action").value("VERIFY_EMAIL"))
                .andExpect(jsonPath("$.steps[0].level").value("REQUIRED"))
                .andExpect(jsonPath("$.steps[0].reason").value("VERIFICATION_REQUIRED"))
                .andExpect(jsonPath("$.steps[0].dismissible").value(false))
                .andExpect(jsonPath("$.steps[0].start.path").value("/" + tenant.slug() + "/auth/verifications/request"));

        // A passing NexxNotify outage does not lift the requirement...
        blocked(NotifyChannel.EMAIL, NotifyChannelBlock.NEXXNOTIFY_UNREACHABLE);
        register(tenant, client, "outage").andExpect(jsonPath("$.status").value("ACTION_REQUIRED"));

        // ...but email that is not set up cannot lock the user out.
        blocked(NotifyChannel.EMAIL, NotifyChannelBlock.NOT_SET_UP);
        register(tenant, client, "no-email")
                .andExpect(jsonPath("$.status").value("AUTHENTICATED"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.actions").isEmpty())
                .andExpect(jsonPath("$.steps").isEmpty());
    }

    @Test
    void aGracePeriodAnnouncesTheDeadlineThenRequiresIt() throws Exception {
        Tenant tenant = tenant();
        String client = clientKey(tenant);
        long userId = createUser(tenant, "graceful", Map.of("email", "graceful@steps.io"));
        String session = signIn(tenant, client, "graceful").get("accessToken").asString();

        authConfig(tenant, Map.of("emailVerificationEnabled", true,
                "enforceEmailVerificationForExistingUsers", true, "verificationGraceDays", 7));

        // The session survives the grace period; the step says when it applies.
        JsonNode step = steps(tenant, session).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString().transform(this::json).get(0);
        assertThat(step.get("action").asString()).isEqualTo("VERIFY_EMAIL");
        assertThat(step.get("level").asString()).isEqualTo("REQUIRED_SOON");
        Instant deadline = Instant.parse(step.get("deadline").asString());
        assertThat(deadline).isBetween(Instant.now().plus(6, ChronoUnit.DAYS), Instant.now().plus(8, ChronoUnit.DAYS));
        assertThat(step.get("dismissible").asBoolean()).isFalse();
        signIn(tenant, client, "graceful");

        change(userId, user -> user.setEmailVerificationDueAt(Instant.now().minusSeconds(60)));
        steps(tenant, session)
                .andExpect(jsonPath("$[0].action").value("VERIFY_EMAIL"))
                .andExpect(jsonPath("$[0].level").value("REQUIRED"))
                .andExpect(jsonPath("$[0].deadline").doesNotExist());
    }

    @Test
    void changingATemporaryPasswordContinuesTheSignIn() throws Exception {
        Tenant tenant = tenant();
        String client = clientKey(tenant);
        long userId = createUser(tenant, "temp", Map.of());
        change(userId, user -> user.setTemporaryPassword(true));

        JsonNode pending = signInJson(tenant, client, "temp");
        assertThat(pending.get("status").asString()).isEqualTo("ACTION_REQUIRED");
        JsonNode step = pending.get("steps").get(0);
        assertThat(step.get("action").asString()).isEqualTo("CHANGE_PASSWORD");
        assertThat(step.get("start").get("path").asString())
                .isEqualTo(tenant.orgPath() + "/users/me/change-password");

        mockMvc.perform(post(step.get("start").get("path").asString())
                        .header("X-Client-Id", client)
                        .header("Authorization", "Bearer " + pending.get("actionToken").asString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", PASSWORD, "newPassword", "a-new-passw0rd"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTHENTICATED"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty());
    }

    @Test
    void aRecommendationCanBeDismissedButARequirementCannot() throws Exception {
        Tenant tenant = tenant();
        String client = clientKey(tenant);
        authConfig(tenant, Map.of("phoneVerificationEnabled", true));
        createUser(tenant, "nophone", Map.of());
        String session = signIn(tenant, client, "nophone").get("accessToken").asString();

        steps(tenant, session)
                .andExpect(jsonPath("$[?(@.action == 'ADD_PHONE')].level").value("RECOMMENDED"))
                .andExpect(jsonPath("$[?(@.action == 'ADD_PHONE')].dismissible").value(true))
                .andExpect(jsonPath("$[?(@.action == 'ADD_PHONE')].start.path")
                        .value(tenant.orgPath() + "/users/me/phones"));
        // Recommendations never reach the older actions list.
        signIn(tenant, client, "nophone");
        assertThat(signInJson(tenant, client, "nophone").get("actions").toString()).doesNotContain("ADD_PHONE");

        mockMvc.perform(post(tenant.orgPath() + "/users/me/steps/ADD_PHONE/dismiss")
                        .header("Authorization", "Bearer " + session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"days\":7}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.action == 'ADD_PHONE')]").isEmpty());
        steps(tenant, session).andExpect(jsonPath("$[?(@.action == 'ADD_PHONE')]").isEmpty());

        mockMvc.perform(post(tenant.orgPath() + "/users/me/steps/CHANGE_PASSWORD/dismiss")
                        .header("Authorization", "Bearer " + session))
                .andExpect(status().isBadRequest());
    }

    @Test
    void optionsDescribeTheSignInThisClientGets() throws Exception {
        Tenant tenant = tenant();
        String client = clientKey(tenant);
        authConfig(tenant, Map.of("passwordResetEnabled", true, "requireEmailVerificationOnRegister", true));

        mockMvc.perform(get("/" + tenant.slug() + "/auth/options").header("X-Client-Id", client))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organisationId").value(tenant.orgId()))
                .andExpect(jsonPath("$.identifiers[0]").value("USERNAME"))
                .andExpect(jsonPath("$.passwordLogin").value(true))
                .andExpect(jsonPath("$.registration").value(true))
                .andExpect(jsonPath("$.emailVerification").value("REQUIRED"))
                .andExpect(jsonPath("$.passwordReset").value(true))
                .andExpect(jsonPath("$.passwordResetChannels[0]").value("EMAIL"));

        // Only what can be sent is offered.
        blocked(NotifyChannel.EMAIL, NotifyChannelBlock.NOT_SET_UP);
        mockMvc.perform(get("/" + tenant.slug() + "/auth/options").header("X-Client-Id", client))
                .andExpect(jsonPath("$.emailVerification").value("OFF"))
                .andExpect(jsonPath("$.passwordResetChannels[?(@ == 'EMAIL')]").isEmpty());
    }

    @Test
    void aRefreshSaysWhatToDoAndARequiredStepStopsItUntilDone() throws Exception {
        Tenant tenant = tenant();
        String client = clientKey(tenant);
        long userId = createUser(tenant, "refresher", Map.of("email", "refresher@steps.io"));
        String refresh = signIn(tenant, client, "refresher").get("refreshToken").asString();

        authConfig(tenant, Map.of("emailVerificationEnabled", true,
                "enforceEmailVerificationForExistingUsers", true, "verificationGraceDays", 7));

        // Not blocking yet: a new session, and a sentence to show the user.
        JsonNode soon = refresh(tenant, client, refresh)
                .andExpect(jsonPath("$.status").value("AUTHENTICATED"))
                .andExpect(jsonPath("$.steps[0].level").value("REQUIRED_SOON"))
                .andExpect(jsonPath("$.steps[0].message").value(containsString("Verify your email address")))
                .andExpect(jsonPath("$.steps[0].message").value(containsString(" by ")))
                .andReturn().getResponse().getContentAsString().transform(this::json);
        refresh = soon.get("refreshToken").asString();

        // Past the deadline: no session, the step, its message and an action token.
        change(userId, user -> user.setEmailVerificationDueAt(Instant.now().minusSeconds(60)));
        refresh(tenant, client, refresh)
                .andExpect(jsonPath("$.status").value("ACTION_REQUIRED"))
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(jsonPath("$.actionToken").isNotEmpty())
                .andExpect(jsonPath("$.steps[0].action").value("VERIFY_EMAIL"))
                .andExpect(jsonPath("$.steps[0].level").value("REQUIRED"))
                .andExpect(jsonPath("$.steps[0].message").value(containsString("to continue")));

        // The refresh token was kept: once the step is done it works again.
        change(userId, user -> user.getEmails().forEach(email -> email.setVerifiedAt(Instant.now())));
        refresh(tenant, client, refresh)
                .andExpect(jsonPath("$.status").value("AUTHENTICATED"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty());
    }

    @Test
    void requiredStepsAreAnnouncedToTheWebhookReceiver() throws Exception {
        Tenant tenant = tenant();
        String client = clientKey(tenant);
        long userId = createUser(tenant, "hooked", Map.of("email", "hooked@steps.io"));

        updateUser(tenant, userId, Map.of("temporaryPassword", true)).andExpect(status().isOk());
        verify(outbox).stepEvent(argThat(user -> user.getId() == userId), eq("USER_STEP_REQUIRED"),
                eq("CHANGE_PASSWORD"), eq("REQUIRED"), isNull());

        JsonNode pending = signInJson(tenant, client, "hooked");
        mockMvc.perform(post(tenant.orgPath() + "/users/me/change-password")
                        .header("X-Client-Id", client)
                        .header("Authorization", "Bearer " + pending.get("actionToken").asString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", PASSWORD, "newPassword", "a-new-passw0rd"))))
                .andExpect(status().isOk());
        verify(outbox).stepEvent(argThat(user -> user.getId() == userId), eq("USER_STEP_COMPLETED"),
                eq("CHANGE_PASSWORD"), isNull(), isNull());

        updateUser(tenant, userId, Map.of("requireEmailVerificationAtNextLogin", true)).andExpect(status().isOk());
        verify(outbox).stepEvent(argThat(user -> user.getId() == userId), eq("USER_STEP_REQUIRED"),
                eq("VERIFY_EMAIL"), eq("REQUIRED"), isNull());
        updateUser(tenant, userId, Map.of("requireEmailVerificationAtNextLogin", false)).andExpect(status().isOk());
        verify(outbox).stepEvent(argThat(user -> user.getId() == userId), eq("USER_STEP_REMOVED"),
                eq("VERIFY_EMAIL"), isNull(), isNull());

        // A whole organisation at once: one event with the count.
        authConfig(tenant, Map.of("emailVerificationEnabled", true,
                "enforceEmailVerificationForExistingUsers", true, "verificationGraceDays", 3));
        verify(outbox).bulkStepEvent(any(), eq("USERS_STEP_REQUIRED"), eq("VERIFY_EMAIL"), eq("REQUIRED_SOON"),
                notNull(), eq(1));
    }

    @Test
    void aUserCanTurnOnTwoStepSignInForTheirOwnAccount() throws Exception {
        Tenant tenant = tenant();
        String client = clientKey(tenant);
        long userId = createUser(tenant, "careful", Map.of("email", "careful@steps.io"));
        String session = signIn(tenant, client, "careful").get("accessToken").asString();

        // Not before the address its codes go to is proven.
        twoFactor(tenant, session, true, PASSWORD).andExpect(status().isBadRequest());
        change(userId, user -> user.getEmails().forEach(email -> email.setVerifiedAt(Instant.now())));
        twoFactor(tenant, session, true, "not-my-password").andExpect(status().isUnauthorized());
        twoFactor(tenant, session, true, PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.twoFactorEnabled").value(true));

        JsonNode pending = signInJson(tenant, client, "careful");
        assertThat(pending.get("status").asString()).isEqualTo("ACTION_REQUIRED");
        assertThat(pending.get("steps").get(0).get("action").asString()).isEqualTo("OTP_NEEDED");
        assertThat(pending.get("steps").get(0).get("message").asString()).startsWith("Enter the sign-in code");

        // An administrator can only turn it off (a lost mailbox), never on.
        updateUser(tenant, userId, Map.of("twoFactorEnabled", false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.twoFactorEnabled").value(false));
        updateUser(tenant, userId, Map.of("twoFactorEnabled", true)).andExpect(status().isBadRequest());
        signIn(tenant, client, "careful");
    }

    // --- helpers -------------------------------------------------------------

    private ResultActions refresh(Tenant tenant, String client, String refreshToken) throws Exception {
        return mockMvc.perform(post("/" + tenant.slug() + "/auth/refresh")
                        .header("X-Client-Id", client)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", refreshToken))))
                .andExpect(status().isOk());
    }

    private ResultActions updateUser(Tenant tenant, long userId, Map<String, Object> body) throws Exception {
        return mockMvc.perform(patch(tenant.orgPath() + "/users/" + userId)
                .header("Authorization", "Bearer " + tenant.boss())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private ResultActions twoFactor(Tenant tenant, String session, boolean enabled, String password)
            throws Exception {
        return mockMvc.perform(put(tenant.orgPath() + "/users/me/two-factor")
                .header("Authorization", "Bearer " + session)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("enabled", enabled, "currentPassword", password))));
    }

    private void blocked(NotifyChannel channel, NotifyChannelBlock block) {
        Map<NotifyChannel, NotifyChannelBlock> blocks = new EnumMap<>(NotifyChannel.class);
        blocks.put(channel, block);
        when(availability.forOrganisation(any())).thenReturn(blocks);
    }

    private Tenant tenant() throws Exception {
        return TestTenants.create(mockMvc, objectMapper, "steps-" + SEQ.incrementAndGet() + "-"
                + Long.toString(System.nanoTime() % 100000, 36));
    }

    private String clientKey(Tenant tenant) throws Exception {
        return TestTenants.client(mockMvc, objectMapper, tenant, "WEB").get("clientKey").asString();
    }

    private void authConfig(Tenant tenant, Map<String, Object> body) throws Exception {
        mockMvc.perform(patch(tenant.orgPath() + "/auth-config")
                        .header("Authorization", "Bearer " + tenant.boss())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk());
    }

    private ResultActions register(Tenant tenant, String client, String username) throws Exception {
        return mockMvc.perform(post("/" + tenant.slug() + "/auth/register")
                        .header("X-Client-Id", client)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("username", username,
                                "email", username + "@steps.io", "password", PASSWORD,
                                "firstName", "S", "lastName", "T"))))
                .andExpect(status().isCreated());
    }

    private long createUser(Tenant tenant, String username, Map<String, String> fields) throws Exception {
        Map<String, Object> body = new HashMap<>(fields);
        body.put("username", username);
        body.put("firstName", username);
        body.put("password", PASSWORD);
        String json = mockMvc.perform(post(tenant.orgPath() + "/users")
                        .header("Authorization", "Bearer " + tenant.boss())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json(json).get("id").asLong();
    }

    private JsonNode signInJson(Tenant tenant, String client, String username) throws Exception {
        return json(mockMvc.perform(post("/" + tenant.slug() + "/auth/login")
                        .header("X-Client-Id", client)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("identifier", username,
                                "identifierType", "USERNAME", "password", PASSWORD))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    /** A sign-in that must end in a session. */
    private JsonNode signIn(Tenant tenant, String client, String username) throws Exception {
        JsonNode response = signInJson(tenant, client, username);
        assertThat(response.get("status").asString()).isEqualTo("AUTHENTICATED");
        return response;
    }

    private ResultActions steps(Tenant tenant, String session) throws Exception {
        return mockMvc.perform(get(tenant.orgPath() + "/users/me/steps").header("Authorization", "Bearer " + session))
                .andExpect(status().isOk());
    }

    private void change(long userId, Consumer<OrganisationUser> edit) {
        transactions.executeWithoutResult(tx -> {
            OrganisationUser user = users.findById(userId).orElseThrow();
            edit.accept(user);
            users.save(user);
        });
    }

    private JsonNode json(String body) {
        return objectMapper.readTree(body);
    }
}

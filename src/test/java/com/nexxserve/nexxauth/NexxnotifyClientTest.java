package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi;
import com.nexxserve.nexxauth.service.notify.NotificationSendException;
import com.nexxserve.nexxauth.service.notify.SendReceipt;
import com.nexxserve.nexxauth.service.notify.NexxnotifyClient;
import com.nexxserve.nexxauth.service.notify.NexxnotifyProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the delivery judgment in {@link NexxnotifyClient}: a send is
 * only considered delivered when nexxnotify reports at least one result with
 * status {@code sent}. In particular, an empty (or missing) result list must be
 * a failure even when nexxnotify answers {@code status: "completed"} — that is
 * the signal that no channel matched the receiver and nothing was sent.
 */
class NexxnotifyClientTest {

    private RestClient.Builder builder;
    private RestClient restClient;
    private RestClient.RequestBodyUriSpec uriSpec;
    private RestClient.RequestBodySpec bodySpec;
    private RestClient.ResponseSpec responseSpec;
    private NexxnotifyClient client;

    @BeforeEach
    void setUp() {
        builder = mock(RestClient.Builder.class);
        restClient = mock(RestClient.class);
        uriSpec = mock(RestClient.RequestBodyUriSpec.class);
        bodySpec = mock(RestClient.RequestBodySpec.class);
        responseSpec = mock(RestClient.ResponseSpec.class);

        when(builder.baseUrl(anyString())).thenReturn(builder);
        when(builder.requestFactory(any(ClientHttpRequestFactory.class))).thenReturn(builder);
        when(builder.defaultHeaders(any())).thenReturn(builder);
        when(builder.requestInterceptor(any())).thenReturn(builder);
        when(builder.clone()).thenReturn(builder);
        when(builder.build()).thenReturn(restClient);

        when(restClient.post()).thenReturn(uriSpec);
        when(uriSpec.uri("/send")).thenReturn(bodySpec);
        when(uriSpec.uri("/flows")).thenReturn(bodySpec);
        when(uriSpec.uri(org.mockito.ArgumentMatchers.eq("/flows/{id}/channels"), any(Object[].class))).thenReturn(bodySpec);
        when(bodySpec.accept(any(org.springframework.http.MediaType[].class))).thenReturn(bodySpec);
        when(bodySpec.body(any(NexxnotifyApi.SendRequest.class))).thenReturn(bodySpec);
        when(bodySpec.body(any(NexxnotifyApi.CreateFlowRequest.class))).thenReturn(bodySpec);
        when(bodySpec.body(any(NexxnotifyApi.CreateChannelRequest.class))).thenReturn(bodySpec);
        when(bodySpec.retrieve()).thenReturn(responseSpec);

        NexxnotifyProperties properties = new NexxnotifyProperties();
        properties.setBaseUrl("http://nexxnotify.example:8080");
        client = new NexxnotifyClient(builder, properties);
    }

    @Test
    void sendsBeyondTheConcurrencyCapAreRefusedQuicklyInsteadOfQueueing() throws Exception {
        NexxnotifyProperties properties = new NexxnotifyProperties();
        properties.setBaseUrl("http://nexxnotify.example:8080");
        properties.setMaxConcurrentSends(1);
        NexxnotifyClient capped = new NexxnotifyClient(builder, properties);
        java.util.concurrent.CountDownLatch inFlight = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        String sentBody = objectMapper.writeValueAsString(
                new NexxnotifyApi.SendResponse("s1", "completed", java.util.List.of(sent("a@b.c", "email"))));
        when(responseSpec.body(String.class)).thenAnswer(call -> {
            inFlight.countDown();
            release.await();
            return sentBody;
        });

        Thread slow = new Thread(() -> capped.sendForOrganisation(null, VerificationDelivery.OTP,
                VerificationChannel.EMAIL, "a@b.c", java.util.Map.of("code", "1")));
        slow.start();
        inFlight.await();
        try {
            assertThatThrownBy(() -> capped.sendForOrganisation(null, VerificationDelivery.OTP,
                    VerificationChannel.EMAIL, "d@e.f", java.util.Map.of("code", "2")))
                    .isInstanceOf(com.nexxserve.nexxauth.service.notify.NotificationSendException.class)
                    .hasMessageContaining("busy");
        } finally {
            release.countDown();
            slow.join();
        }
    }

    private final tools.jackson.databind.ObjectMapper objectMapper = new tools.jackson.databind.ObjectMapper();

    private void respond(NexxnotifyApi.SendResponse response) {
        try {
            when(responseSpec.body(String.class)).thenReturn(objectMapper.writeValueAsString(response));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private NexxnotifyApi.SendResult sent(String receiver, String channel) {
        return new NexxnotifyApi.SendResult(receiver, channel, "sent", null, null);
    }

    private NexxnotifyApi.SendResult failed(String receiver, String channel, String error) {
        return new NexxnotifyApi.SendResult(receiver, channel, "failed", error, null);
    }

    @Test
    void emptyResultsWithCompletedStatusIsADeliveryFailure() {
        respond(new NexxnotifyApi.SendResponse("ntf_1", "completed", List.of()));

        assertThatThrownBy(() -> client.sendForOrganisation(null, VerificationDelivery.OTP, VerificationChannel.EMAIL,
                "a@b.com", Map.of("code", "123456")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("could not be delivered");
    }

    @Test
    void missingResultsWithCompletedStatusIsADeliveryFailure() {
        respond(new NexxnotifyApi.SendResponse("ntf_2", "completed", null));

        assertThatThrownBy(() -> client.sendForOrganisation(null, VerificationDelivery.OTP, VerificationChannel.SMS,
                "+15551234567", Map.of("code", "123456")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("could not be delivered");
    }

    @Test
    void anySentResultCountsAsDelivered() {
        respond(new NexxnotifyApi.SendResponse("ntf_3", "completed",
                List.of(sent("a@b.com", "email"))));

        assertThatCode(() -> client.sendForOrganisation(null, VerificationDelivery.OTP, VerificationChannel.EMAIL,
                "a@b.com", Map.of("code", "123456"))).doesNotThrowAnyException();
    }

    @Test
    void aQueuedResultIsOnItsWayNotAFailure() {
        respond(new NexxnotifyApi.SendResponse("ntf_q", "accepted",
                List.of(new NexxnotifyApi.SendResult("a@b.com", "email", "queued", null, null))));

        assertThat(client.sendForOrganisation(null, VerificationDelivery.OTP, VerificationChannel.EMAIL,
                "a@b.com", Map.of("code", "123456")))
                .isEqualTo(new SendReceipt("ntf_q", com.nexxserve.nexxauth.entity.NotificationStatus.SENT));
    }

    @Test
    void anImmediateFailureCarriesItsReason() {
        respond(new NexxnotifyApi.SendResponse("ntf_f", "completed",
                List.of(new NexxnotifyApi.SendResult("+250788000000", "sms", "failed", "21211 Invalid 'To'",
                        "invalid_recipient"))));

        assertThatThrownBy(() -> client.sendForOrganisation(null, VerificationDelivery.OTP, VerificationChannel.SMS,
                "+250788000000", Map.of("code", "123456")))
                .isInstanceOfSatisfying(NotificationSendException.class, e -> assertThat(e.code())
                        .isEqualTo(com.nexxserve.nexxauth.entity.NotificationFailureCode.INVALID_RECIPIENT));
    }

    @Test
    void onlyFailedOrSkippedResultsIsADeliveryFailure() {
        respond(new NexxnotifyApi.SendResponse("ntf_4", "partial_failure",
                List.of(failed("a@b.com", "email", "provider rejected"))));

        assertThatThrownBy(() -> client.sendForOrganisation(null, VerificationDelivery.OTP, VerificationChannel.EMAIL,
                "a@b.com", Map.of("code", "123456")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("could not be delivered");
    }

    @Test
    void sendFailsCleanlyWhenNotifierNotConfigured() {
        // No base URL configured: the client is inert and fails fast instead
        // of attempting a network call.
        NexxnotifyClient unconfigured = new NexxnotifyClient(builder, new NexxnotifyProperties());

        assertThatThrownBy(() -> unconfigured.sendForOrganisation(null, VerificationDelivery.OTP, VerificationChannel.EMAIL,
                "a@b.com", Map.of("code", "123456")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not configured");

        verify(restClient, org.mockito.Mockito.never()).post();
    }

    @Test
    void requestBodyUsesFlowIdAndOnlyTheChannelAddress() {
        respond(new NexxnotifyApi.SendResponse("ntf_5", "completed",
                List.of(sent("+15551234567", "sms"))));

        client.sendForOrganisation(null, VerificationDelivery.OTP, VerificationChannel.SMS,
                "+15551234567", Map.of("code", "123456"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<NexxnotifyApi.SendRequest> captor =
                ArgumentCaptor.forClass(NexxnotifyApi.SendRequest.class);
        verify(bodySpec).body(captor.capture());
        NexxnotifyApi.SendRequest sent = captor.getValue();

        assertThat(sent.flow_id()).isEqualTo("otp_sms");
        assertThat(sent.variables()).isEqualTo(Map.of("code", "123456"));
        assertThat(sent.receivers()).containsExactly(Map.of("phone", "+15551234567"));
    }

    @Test
    void ensureOrganisationFlowCreatesEmailAndSmsChannels() {
        Organisation org = new Organisation();
        org.setId(42L);
        org.setName("Acme Healthcare");
        org.setSlug("acme");

        client.ensureOrganisationFlow(org, true);

        ArgumentCaptor<NexxnotifyApi.CreateFlowRequest> captor =
                ArgumentCaptor.forClass(NexxnotifyApi.CreateFlowRequest.class);
        verify(bodySpec).body(captor.capture());
        NexxnotifyApi.CreateFlowRequest created = captor.getValue();

        assertThat(created.id()).isEqualTo("org_42_auth");
        assertThat(created.name()).isEqualTo("Acme Healthcare Auth");
        assertThat(created.channels()).hasSize(2);
        assertThat(created.channels().stream().map(NexxnotifyApi.CreateChannelRequest::channel))
                .containsExactly("email", "sms");
    }

    @Test
    void ensureOrganisationFlowCreatesEmailOnlyWhenSmsFalse() {
        Organisation org = new Organisation();
        org.setId(7L);
        org.setName("Beta Clinic");
        org.setSlug("beta");

        client.ensureOrganisationFlow(org, false);

        ArgumentCaptor<NexxnotifyApi.CreateFlowRequest> captor =
                ArgumentCaptor.forClass(NexxnotifyApi.CreateFlowRequest.class);
        verify(bodySpec).body(captor.capture());
        NexxnotifyApi.CreateFlowRequest created = captor.getValue();

        assertThat(created.id()).isEqualTo("org_7_auth");
        assertThat(created.channels()).hasSize(1);
        assertThat(created.channels().get(0).channel()).isEqualTo("email");
    }

    @Test
    void sendForOrganisationUsesDedicatedFlowId() {
        respond(new NexxnotifyApi.SendResponse("ntf_6", "completed",
                List.of(sent("user@example.com", "email"))));

        Organisation org = new Organisation();
        org.setId(99L);
        org.setName("Delta Org");
        org.setSlug("delta");

        client.sendForOrganisation(org, VerificationDelivery.OTP, VerificationChannel.EMAIL,
                "user@example.com", Map.of("code", "654321"));

        ArgumentCaptor<NexxnotifyApi.SendRequest> captor =
                ArgumentCaptor.forClass(NexxnotifyApi.SendRequest.class);
        verify(bodySpec).body(captor.capture());
        NexxnotifyApi.SendRequest sent = captor.getValue();

        assertThat(sent.flow_id()).isEqualTo("org_99_auth");
        assertThat(sent.variables()).isEqualTo(Map.of("code", "654321"));
        assertThat(sent.receivers()).containsExactly(Map.of("email", "user@example.com"));
    }
}
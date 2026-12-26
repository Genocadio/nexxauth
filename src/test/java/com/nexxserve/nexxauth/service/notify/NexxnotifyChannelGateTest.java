package com.nexxserve.nexxauth.service.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.nexxserve.nexxauth.entity.NotificationFailureCode;
import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.nexxserve.nexxauth.service.platform.PlatformServicePolicy;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

/** A channel switched off for a platform never reaches NexxNotify. */
class NexxnotifyChannelGateTest {

    private final AtomicInteger requests = new AtomicInteger();
    private HttpServer server;
    private NexxnotifyClient client;
    private final PlatformServicePolicy policy = mock(PlatformServicePolicy.class);

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        server.start();
        NexxnotifyProperties properties = new NexxnotifyProperties();
        properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        client = new NexxnotifyClient(RestClient.builder(), properties);
        client.setServicePolicy(policy);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void aClosedChannelIsRefusedBeforeAnyRequest() {
        when(policy.channelUsable(eq(9L), eq(NotifyChannel.SMS))).thenReturn(false);
        assertThatThrownBy(() -> client.sendForOrganisation(organisation(9L), VerificationDelivery.values()[0],
                VerificationChannel.SMS, "+250788000000", Map.of()))
                .isInstanceOf(NotificationSendException.class)
                .hasMessageContaining("sms is turned off")
                .satisfies(e -> assertThat(((NotificationSendException) e).code())
                        .isEqualTo(NotificationFailureCode.SERVICE_UNAVAILABLE));
        assertThat(requests.get()).isZero();
    }

    @Test
    void anOpenChannelGoesOnToNexxnotify() {
        when(policy.channelUsable(any(), any())).thenReturn(true);
        assertThatThrownBy(() -> client.sendForOrganisation(organisation(9L), VerificationDelivery.values()[0],
                VerificationChannel.EMAIL, "a@b.co", Map.of()))
                .isInstanceOf(NotificationSendException.class);
        assertThat(requests.get()).isPositive();
    }

    private static Organisation organisation(Long platformId) {
        Platform platform = new Platform();
        platform.setId(platformId);
        Organisation organisation = new Organisation();
        organisation.setId(1L);
        organisation.setSlug("gate-org");
        organisation.setPlatform(platform);
        return organisation;
    }
}

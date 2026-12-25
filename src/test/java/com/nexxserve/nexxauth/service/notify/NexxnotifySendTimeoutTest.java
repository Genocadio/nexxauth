package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.entity.NotificationFailureCode;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A send gives up sooner than other nexxnotify calls: it holds the caller's
 * database connection while it waits.
 */
class NexxnotifySendTimeoutTest {

    private static final long ANSWER_DELAY_MS = 800;

    private HttpServer slowNexxnotify;
    private NexxnotifyClient client;

    @BeforeEach
    void startSlowServer() throws IOException {
        slowNexxnotify = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        slowNexxnotify.createContext("/", exchange -> {
            sleep();
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        slowNexxnotify.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        slowNexxnotify.start();

        NexxnotifyProperties properties = new NexxnotifyProperties();
        properties.setBaseUrl("http://127.0.0.1:" + slowNexxnotify.getAddress().getPort());
        properties.setReadTimeoutMs(5_000);
        properties.setSendReadTimeoutMs(200);
        client = new NexxnotifyClient(RestClient.builder(), properties);
    }

    @AfterEach
    void stopServer() {
        slowNexxnotify.stop(0);
    }

    @Test
    void aSlowSendTimesOutWhileOtherCallsStillWait() {
        long started = System.nanoTime();
        assertThatThrownBy(() -> client.sendForOrganisation(null, VerificationDelivery.OTP,
                VerificationChannel.EMAIL, "a@b.com", Map.of("code", "123456")))
                .isInstanceOfSatisfying(NotificationSendException.class,
                        e -> assertThat(e.code()).isEqualTo(NotificationFailureCode.SERVICE_UNAVAILABLE));
        assertThat((System.nanoTime() - started) / 1_000_000).isLessThan(ANSWER_DELAY_MS);

        assertThat(client.checkHealth()).isTrue();
    }

    private static void sleep() {
        try {
            Thread.sleep(ANSWER_DELAY_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

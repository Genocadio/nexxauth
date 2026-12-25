package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.entity.NotificationFailureCode;
import com.nexxserve.nexxauth.entity.NotificationStatus;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@code GET /sends/{id}} against a stand-in nexxnotify. */
class NexxnotifySendStatusTest {

    /** Path → (HTTP status, body) the stand-in answers with. */
    private final Map<String, Map.Entry<Integer, String>> answers = new ConcurrentHashMap<>();
    private HttpServer server;
    private NexxnotifyClient client;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/sends/", exchange -> {
            Map.Entry<Integer, String> answer = answers.getOrDefault(exchange.getRequestURI().getPath(),
                    Map.entry(404, ""));
            byte[] body = answer.getValue().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(answer.getKey(), body.length == 0 ? -1 : body.length);
            if (body.length > 0) {
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.start();
        NexxnotifyProperties properties = new NexxnotifyProperties();
        properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        client = new NexxnotifyClient(RestClient.builder(), properties);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void theResultForTheSendsChannelIsRead() {
        answers.put("/sends/s-1", Map.entry(200, """
                {"id":"s-1","status":"completed","results":[
                  {"receiver":"a@b.co","channel":"email","status":"delivered"},
                  {"receiver":"+250788000000","channel":"sms","status":"failed","error":"30003 Unreachable",
                   "error_code":"expired"}]}"""));
        assertThat(client.sendStatus("s-1", VerificationChannel.SMS))
                .contains(new DeliveryReport(NotificationStatus.FAILED, NotificationFailureCode.EXPIRED));
        assertThat(client.sendStatus("s-1", VerificationChannel.EMAIL))
                .contains(new DeliveryReport(NotificationStatus.DELIVERED, null));
    }

    @Test
    void aKnownSendWithNothingFinalIsStillSent() {
        answers.put("/sends/s-2", Map.entry(200, """
                {"id":"s-2","results":[{"channel":"sms","status":"something-new"}]}"""));
        assertThat(client.sendStatus("s-2", VerificationChannel.SMS))
                .contains(new DeliveryReport(NotificationStatus.SENT, null));
    }

    @Test
    void anUnknownSendHasNoReportAndAnOutageIsAnError() {
        assertThat(client.sendStatus("missing", VerificationChannel.SMS)).isEmpty();
        answers.put("/sends/s-3", Map.entry(503, "{}"));
        assertThatThrownBy(() -> client.sendStatus("s-3", VerificationChannel.SMS))
                .isInstanceOf(NotificationSendException.class);
    }
}

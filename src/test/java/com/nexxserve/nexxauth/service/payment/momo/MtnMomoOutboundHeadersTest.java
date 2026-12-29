package com.nexxserve.nexxauth.service.payment.momo;

import static org.assertj.core.api.Assertions.assertThat;

import com.nexxserve.nexxauth.entity.Payment;
import com.nexxserve.nexxauth.entity.PaymentMode;
import com.nexxserve.nexxauth.service.payment.ProviderCredentials;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;

/**
 * In the running application, with NexxNotify's API key set, calls to MTN carry
 * only what MTN needs. A shared client builder once let NexxNotify's interceptor
 * put its Bearer token over MoMo's Basic login (MTN: 400) and its API key on
 * every request.
 */
@SpringBootTest(properties = "app.nexxnotify.api-key=nexxnotify-secret-key")
class MtnMomoOutboundHeadersTest {

    private static final HttpServer MTN = start();
    private static final List<Map<String, List<String>>> REQUESTS = new CopyOnWriteArrayList<>();

    @Autowired
    private MtnMomoPaymentProvider provider;
    @Autowired
    private ApplicationContext context;

    @DynamicPropertySource
    static void mtnAddress(DynamicPropertyRegistry registry) {
        registry.add("app.nexxpay.momo.base-urls", MtnMomoOutboundHeadersTest::baseUrl);
    }

    @AfterAll
    static void stop() {
        MTN.stop(0);
    }

    @Test
    void mtnGetsOnlyItsOwnHeaders() {
        ProviderCredentials keys = new ProviderCredentials(PaymentMode.MANAGED, Map.of(
                "baseUrl", baseUrl(), "targetEnvironment", "mtnrwanda", "subscriptionKey", "sub-key",
                "apiUser", "0b9f5c2e-6f0a-4f43-9d2b-1d9a1c7c2a11", "apiKey", "api-key"));
        assertThat(provider.test(keys)).isNull();
        Payment payment = new Payment();
        payment.setId(7L);
        payment.setCurrency("RWF");
        payment.setAmountMinor(1500L);
        payment.setPayer("+250788123456");
        payment.setProviderReference("ref-7");
        provider.charge(payment, keys);
        provider.check(payment, keys);

        assertThat(REQUESTS).hasSizeGreaterThanOrEqualTo(3);
        for (Map<String, List<String>> headers : REQUESTS) {
            assertThat(headers).doesNotContainKey("X-api-key");
            assertThat(headers.get("Authorization")).noneMatch(v -> v.contains("nexxnotify"));
            assertThat(headers).doesNotContainKey("Accept-encoding");
        }
        // The token request: Basic login and the subscription key, nothing else of note.
        Map<String, List<String>> token = REQUESTS.getFirst();
        assertThat(token.get("Authorization")).singleElement().asString().startsWith("Basic ");
        assertThat(token).doesNotContainKeys("Content-type", "X-target-environment");
    }

    @Test
    void everyBeanGetsItsOwnClientBuilder() {
        assertThat(context.getBean(RestClient.Builder.class)).isNotSameAs(context.getBean(RestClient.Builder.class));
    }

    private static String baseUrl() {
        return "http://127.0.0.1:" + MTN.getAddress().getPort();
    }

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                REQUESTS.add(Map.copyOf(exchange.getRequestHeaders()));
                exchange.getRequestBody().readAllBytes();
                String path = exchange.getRequestURI().getPath();
                byte[] body = path.endsWith("/token/") ? "{\"access_token\":\"t\",\"expires_in\":3600}".getBytes()
                        : "GET".equals(exchange.getRequestMethod()) ? "{\"status\":\"PENDING\"}".getBytes()
                        : new byte[0];
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(body.length == 0 ? 202 : 200, body.length == 0 ? -1 : body.length);
                if (body.length > 0) {
                    exchange.getResponseBody().write(body);
                }
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

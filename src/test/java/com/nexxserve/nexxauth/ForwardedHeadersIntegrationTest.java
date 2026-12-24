package com.nexxserve.nexxauth;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Client IP and scheme behind a proxy, through the real embedded Tomcat (the
 * RemoteIpValve is not part of MockMvc). The test connects from 127.0.0.1, a
 * trusted proxy address, exactly like the Heroku router or the console proxy.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.rate-limit.login.capacity=2",
        "app.rate-limit.login.refill-per-minute=1"
})
class ForwardedHeadersIntegrationTest {

    @LocalServerPort
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void fakeLeftmostForwardedForDoesNotBuyAFreshRateLimitBudget() throws Exception {
        // The proxy appends the real client (203.0.113.9) on the right; the
        // attacker controls everything to its left.
        assertThat(login("6.6.6.1, 203.0.113.9")).isEqualTo(401);
        assertThat(login("6.6.6.2, 203.0.113.9")).isEqualTo(401);
        assertThat(login("6.6.6.3, 203.0.113.9")).isEqualTo(429);
    }

    @Test
    void distinctClientsBehindTheProxyGetTheirOwnBudget() throws Exception {
        // Not everyone behind the proxy shares one bucket.
        assertThat(login("198.51.100.1")).isEqualTo(401);
        assertThat(login("198.51.100.2")).isEqualTo(401);
        assertThat(login("198.51.100.3")).isEqualTo(401);
    }

    @Test
    void hstsIsSentBehindTlsTermination() throws Exception {
        HttpResponse<Void> viaTls = http.send(HttpRequest.newBuilder(uri("/health"))
                .header("X-Forwarded-Proto", "https").GET().build(), HttpResponse.BodyHandlers.discarding());
        assertThat(viaTls.headers().firstValue("Strict-Transport-Security")).isPresent();

        HttpResponse<Void> plain = http.send(HttpRequest.newBuilder(uri("/health")).GET().build(),
                HttpResponse.BodyHandlers.discarding());
        assertThat(plain.headers().firstValue("Strict-Transport-Security")).isEmpty();
    }

    private int login(String forwardedFor) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(uri("/auth/login"))
                .header("Content-Type", "application/json")
                .header("X-Forwarded-For", forwardedFor)
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"email\":\"nobody-fwd@example.com\",\"password\":\"wrong-password\"}"))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }
}

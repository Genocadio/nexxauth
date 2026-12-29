package com.nexxserve.nexxauth.service.payment.momo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nexxserve.nexxauth.entity.Payment;
import com.nexxserve.nexxauth.entity.PaymentFailureCode;
import com.nexxserve.nexxauth.entity.PaymentMode;
import com.nexxserve.nexxauth.entity.PaymentStatus;
import com.nexxserve.nexxauth.service.payment.ProviderCredentials;
import com.nexxserve.nexxauth.service.payment.ProviderResult;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/** The MTN MoMo provider against a small fake of MTN's Collection API. */
class MtnMomoPaymentProviderTest {

    private HttpServer mtn;
    private String baseUrl;
    private MtnMomoPaymentProvider provider;
    private final AtomicInteger tokenCalls = new AtomicInteger();
    /** MTN answers 411 to a POST without a body length, so every token request must carry one. */
    private final List<String> tokenLengths = new CopyOnWriteArrayList<>();
    private final List<Map<String, String>> payRequests = new CopyOnWriteArrayList<>();
    private final List<String> payBodies = new CopyOnWriteArrayList<>();
    /** What GET requesttopay/{ref} answers: status code and body, per reference. */
    private final Map<String, Answer> statuses = new ConcurrentHashMap<>();
    private volatile Answer payAnswer = new Answer(202, "");
    private volatile Answer tokenAnswer = new Answer(200,
            "{\"access_token\":\"tok-1\",\"token_type\":\"access_token\",\"expires_in\":3600}");

    private record Answer(int status, String body) {
    }

    @BeforeEach
    void start() throws IOException {
        mtn = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mtn.createContext("/collection/token/", exchange -> {
            tokenCalls.incrementAndGet();
            tokenLengths.add(String.valueOf(exchange.getRequestHeaders().getFirst("Content-Length")));
            reply(exchange, tokenAnswer);
        });
        mtn.createContext("/collection/v1_0/requesttopay", exchange -> {
            if ("POST".equals(exchange.getRequestMethod())) {
                payRequests.add(Map.of(
                        "authorization", String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")),
                        "reference", String.valueOf(exchange.getRequestHeaders().getFirst("X-Reference-Id")),
                        "environment", String.valueOf(exchange.getRequestHeaders().getFirst("X-Target-Environment")),
                        "subscription", String.valueOf(exchange.getRequestHeaders()
                                .getFirst("Ocp-Apim-Subscription-Key"))));
                payBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                reply(exchange, payAnswer);
                return;
            }
            String path = exchange.getRequestURI().getPath();
            String reference = path.substring(path.lastIndexOf('/') + 1);
            reply(exchange, statuses.getOrDefault(reference, new Answer(404, "{}")));
        });
        mtn.start();
        baseUrl = "http://127.0.0.1:" + mtn.getAddress().getPort();
        provider = new MtnMomoPaymentProvider(RestClient.builder(),
                new MtnMomoProperties(List.of(baseUrl), 1000, 2000));
    }

    @AfterEach
    void stop() {
        mtn.stop(0);
    }

    @Test
    void aChargeIsARequestToPayThatStaysPendingUntilMtnSaysHowItEnded() {
        Payment payment = payment("RWF", 1500, "+250 788 123 456");
        payment.setProviderReference(provider.newReference(payment));

        ProviderResult result = provider.charge(payment, keys("mtnrwanda"));

        assertThat(result.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(result.providerReference()).isEqualTo(payment.getProviderReference());
        Map<String, String> sent = payRequests.getFirst();
        assertThat(sent).containsEntry("authorization", "Bearer tok-1")
                .containsEntry("reference", payment.getProviderReference())
                .containsEntry("environment", "mtnrwanda")
                .containsEntry("subscription", "sub-key");
        assertThat(payBodies.getFirst()).contains("\"amount\":\"1500\"").contains("\"currency\":\"RWF\"")
                .contains("\"partyIdType\":\"MSISDN\"").contains("\"partyId\":\"250788123456\"");

        statuses.put(payment.getProviderReference(), new Answer(200,
                "{\"status\":\"PENDING\",\"amount\":\"1500\"}"));
        assertThat(provider.check(payment, keys("mtnrwanda")).status()).isEqualTo(PaymentStatus.PENDING);
        statuses.put(payment.getProviderReference(), new Answer(200,
                "{\"status\":\"SUCCESSFUL\",\"financialTransactionId\":\"123\"}"));
        assertThat(provider.check(payment, keys("mtnrwanda")).status()).isEqualTo(PaymentStatus.SUCCEEDED);
        // One token for all of it, asked for with a body length (MTN refuses a POST without one).
        assertThat(tokenCalls.get()).isEqualTo(1);
        assertThat(tokenLengths).containsExactly("0");
    }

    @Test
    void mtnsReasonsBecomeNexxpaysFailureCodes() {
        Payment payment = payment("RWF", 100, "+250788000001");
        payment.setProviderReference("ref-funds");
        statuses.put("ref-funds", new Answer(200, "{\"status\":\"FAILED\",\"reason\":\"NOT_ENOUGH_FUNDS\"}"));
        ProviderResult funds = provider.check(payment, keys("mtnrwanda"));
        assertThat(funds.failureCode()).isEqualTo(PaymentFailureCode.INSUFFICIENT_FUNDS);

        payment.setProviderReference("ref-rejected");
        statuses.put("ref-rejected", new Answer(200,
                "{\"status\":\"FAILED\",\"reason\":{\"code\":\"APPROVAL_REJECTED\",\"message\":\"x\"}}"));
        assertThat(provider.check(payment, keys("mtnrwanda")).failureCode()).isEqualTo(PaymentFailureCode.DECLINED);

        assertThat(MtnMomoPaymentProvider.failureCode("PAYER_NOT_FOUND")).isEqualTo(PaymentFailureCode.PAYER_INVALID);
        assertThat(MtnMomoPaymentProvider.failureCode("PAYER_LIMIT_REACHED"))
                .isEqualTo(PaymentFailureCode.LIMIT_EXCEEDED);
        assertThat(MtnMomoPaymentProvider.failureCode("COULD_NOT_PERFORM_TRANSACTION"))
                .isEqualTo(PaymentFailureCode.EXPIRED);
        assertThat(MtnMomoPaymentProvider.failureCode("SOMETHING_NEW")).isEqualTo(PaymentFailureCode.PROVIDER_ERROR);
    }

    @Test
    void anUnknownOutcomeIsLeftPendingNeverGuessed() {
        Payment payment = payment("RWF", 100, "+250788000002");
        payment.setProviderReference("ref-unknown");
        // MTN errors: the outcome is unknown, so the call throws and the payment is checked later.
        payAnswer = new Answer(500, "{}");
        assertThatThrownBy(() -> provider.charge(payment, keys("mtnrwanda")))
                .isInstanceOf(RestClientResponseException.class);
        // Already received under this reference: pending.
        payAnswer = new Answer(409, "{\"code\":\"RESOURCE_ALREADY_EXIST\"}");
        assertThat(provider.charge(payment, keys("mtnrwanda")).status()).isEqualTo(PaymentStatus.PENDING);
        // Not known to MTN (yet): pending; it expires if never found.
        assertThat(provider.check(payment, keys("mtnrwanda")).status()).isEqualTo(PaymentStatus.PENDING);
        // A clear refusal fails.
        payAnswer = new Answer(400, "{\"code\":\"PAYER_NOT_FOUND\"}");
        assertThat(provider.charge(payment, keys("mtnrwanda")).failureCode())
                .isEqualTo(PaymentFailureCode.PAYER_INVALID);
    }

    @Test
    void mtnsSandboxIsSentEuros() {
        Payment payment = payment("RWF", 2500, "+46733123450");
        payment.setProviderReference("ref-eur");
        provider.charge(payment, keys("sandbox"));
        assertThat(payBodies.getFirst()).contains("\"currency\":\"EUR\"").contains("\"amount\":\"2500\"");
        assertThat(MtnMomoPaymentProvider.amount(payment("EUR", 1550, "+1"))).isEqualTo("15.50");
    }

    @Test
    void testingKeysGetsATokenAndSaysWhatIsWrong() {
        assertThat(provider.test(keys("mtnrwanda"))).isNull();
        tokenAnswer = new Answer(401, "{\"error\":\"invalid_client\"}");
        assertThat(provider.test(keys("mtnrwanda"))).contains("refused").contains("invalid_client");
        // What MTN said is shown, short; an empty answer just gives the status.
        tokenAnswer = new Answer(400, "{\"error\":\"invalid_request\"}");
        assertThat(provider.test(keys("mtnrwanda"))).contains("400").contains("invalid_request");
        tokenAnswer = new Answer(500, "{\"error\":\"login_failed\"}");
        assertThat(provider.test(keys("mtnrwanda"))).contains("did not accept this API user and API key");
        // An address that is not allowed is never called.
        int before = tokenCalls.get();
        ProviderCredentials elsewhere = new ProviderCredentials(PaymentMode.BYOK, Map.of(
                "baseUrl", "https://evil.example", "targetEnvironment", "mtnrwanda", "subscriptionKey", "s",
                "apiUser", "u", "apiKey", "k"));
        assertThat(provider.test(elsewhere)).contains("not allowed");
        assertThat(tokenCalls.get()).isEqualTo(before);
    }

    private ProviderCredentials keys(String environment) {
        return new ProviderCredentials(PaymentMode.MANAGED, Map.of(
                "baseUrl", baseUrl, "targetEnvironment", environment, "subscriptionKey", "sub-key",
                "apiUser", "0b9f5c2e-6f0a-4f43-9d2b-1d9a1c7c2a11", "apiKey", "api-key"));
    }

    private static Payment payment(String currency, long amountMinor, String payer) {
        Payment payment = new Payment();
        payment.setId(42L);
        payment.setCurrency(currency);
        payment.setAmountMinor(amountMinor);
        payment.setPayer(payer);
        payment.setReference("order-42");
        return payment;
    }

    private static void reply(HttpExchange exchange, Answer answer) throws IOException {
        byte[] body = answer.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        if (body.length == 0) {
            exchange.sendResponseHeaders(answer.status(), -1);
        } else {
            exchange.sendResponseHeaders(answer.status(), body.length);
            exchange.getResponseBody().write(body);
        }
        exchange.close();
    }
}

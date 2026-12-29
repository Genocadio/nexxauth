package com.nexxserve.nexxauth.service.payment.momo;

import com.nexxserve.nexxauth.dto.response.PaymentProviderField;
import com.nexxserve.nexxauth.entity.Payment;
import com.nexxserve.nexxauth.entity.PaymentFailureCode;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.service.payment.PaymentProvider;
import com.nexxserve.nexxauth.service.payment.ProviderCredentials;
import com.nexxserve.nexxauth.service.payment.ProviderResult;
import com.nexxserve.nexxauth.util.Hashes;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * MTN Mobile Money, Collection product ("request to pay"): the payer gets a
 * prompt on their phone and approves it with their PIN.
 *
 * <ul>
 *   <li>The reference ({@code X-Reference-Id}, a UUID) is chosen and saved
 *       before the call, so a payment whose call timed out is still found.</li>
 *   <li>{@code 202} only means MTN took the request: the payment stays
 *       pending until {@code GET requesttopay/{reference}} says how it ended.
 *       NexxPay polls that, so MTN's callbacks (unsigned) are not used.</li>
 *   <li>MTN's sandbox takes only EUR: there the amount is sent as EUR.</li>
 *   <li>Access tokens are cached per set of keys until shortly before they expire.</li>
 * </ul>
 * MTN's wording never reaches tenants: answers become {@link ProviderResult}s,
 * and MTN's text is logged here.
 */
@Component
public class MtnMomoPaymentProvider implements PaymentProvider {

    static final String BASE_URL = "baseUrl";
    static final String TARGET_ENVIRONMENT = "targetEnvironment";
    static final String SUBSCRIPTION_KEY = "subscriptionKey";
    static final String API_USER = "apiUser";
    static final String API_KEY = "apiKey";
    static final String SANDBOX_ENVIRONMENT = "sandbox";

    private static final Logger log = LoggerFactory.getLogger(MtnMomoPaymentProvider.class);
    /** MTN's keys are letters and digits only (32 hex characters today). */
    private static final String KEY_PATTERN = "[A-Za-z0-9]{16,128}";
    /**
     * MTN documents the API user and key as plain strings: any visible ASCII
     * (they travel in an HTTP header), no spaces; the user without ':' since
     * Basic auth joins them as user:key.
     */
    private static final String API_USER_PATTERN = "[\\x21-\\x39\\x3B-\\x7E]{1,256}";
    private static final String API_KEY_PATTERN = "[\\x21-\\x7E]{1,256}";
    private static final Set<String> PAYER_INVALID = Set.of("PAYER_NOT_FOUND", "PAYEE_NOT_FOUND",
            "SENDER_ACCOUNT_NOT_ACTIVE", "INVALID_PAYER", "ACCOUNTHOLDER_NOT_ACTIVE");
    private static final Set<String> LIMIT = Set.of("PAYER_LIMIT_REACHED", "PAYEE_LIMIT_REACHED",
            "TRANSACTION_LIMIT_REACHED");
    private static final Set<String> DECLINED = Set.of("APPROVAL_REJECTED", "TRANSACTION_CANCELED",
            "TRANSACTION_CANCELLED", "NOT_ALLOWED", "REJECTED");
    private static final Set<String> EXPIRED = Set.of("EXPIRED", "COULD_NOT_PERFORM_TRANSACTION");
    /** A token is renewed this long before MTN says it expires. */
    private static final long TOKEN_MARGIN_SECONDS = 60;

    private final RestClient http;
    private final HttpClient jdk;
    private final Duration readTimeout;
    private final ObjectMapper json;
    private final List<String> baseUrls;
    private final List<PaymentProviderField> fields;
    private final Map<String, Token> tokens = new ConcurrentHashMap<>();

    public MtnMomoPaymentProvider(RestClient.Builder builder, MtnMomoProperties properties) {
        this.jdk = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofMillis(properties.connectTimeoutMs()))
                .build();
        this.readTimeout = Duration.ofMillis(properties.readTimeoutMs());
        this.http = client(builder, jdk, readTimeout);
        this.json = JsonMapper.builder().build();
        this.baseUrls = properties.baseUrls();
        this.fields = List.of(
                PaymentProviderField.choice(BASE_URL, "MTN API address", properties.baseUrls(),
                        "MTN's sandbox for testing; the production address from your MTN onboarding to go live"),
                PaymentProviderField.text(TARGET_ENVIRONMENT, "Target environment", SANDBOX_ENVIRONMENT,
                        "[a-z0-9]{2,40}",
                        "X-Target-Environment: \"sandbox\" for testing, or your country's value from MTN "
                                + "(for example mtnrwanda or mtnuganda)"),
                new PaymentProviderField(SUBSCRIPTION_KEY, "Collection subscription key", true, true, null,
                        List.of(), KEY_PATTERN,
                        "Primary key of your Collections subscription on the MTN MoMo portal (not Remittances "
                                + "or Disbursements)"),
                PaymentProviderField.text(API_USER, "API user", null, API_USER_PATTERN,
                        "The API user id MTN gave you, or the one you created in the sandbox"),
                new PaymentProviderField(API_KEY, "API key", true, true, null, List.of(), API_KEY_PATTERN,
                        "The API key of that API user"));
    }

    @Override
    public PaymentMethod method() {
        return PaymentMethod.MOMO;
    }

    @Override
    public String id() {
        return "mtn-momo";
    }

    @Override
    public String name() {
        return "MTN MoMo";
    }

    @Override
    public List<PaymentProviderField> fields() {
        return fields;
    }

    @Override
    public String newReference(Payment payment) {
        return UUID.randomUUID().toString();
    }

    @Override
    public ProviderResult charge(Payment payment, ProviderCredentials credentials) {
        Keys keys = keys(credentials);
        String reference = payment.getProviderReference() != null ? payment.getProviderReference()
                : newReference(payment);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("amount", amount(payment));
        body.put("currency", keys.sandbox() ? "EUR" : payment.getCurrency());
        body.put("externalId", String.valueOf(payment.getId()));
        body.put("payer", Map.of("partyIdType", "MSISDN", "partyId", msisdn(payment.getPayer())));
        body.put("payerMessage", text(payment.getDescription() != null ? payment.getDescription()
                : payment.getReference(), "Payment"));
        body.put("payeeNote", text(payment.getReference(), "Payment " + payment.getId()));
        try {
            http.post().uri(keys.baseUrl() + "/collection/v1_0/requesttopay")
                    .headers(h -> {
                        h.setBearerAuth(token(keys));
                        h.set("X-Reference-Id", reference);
                        h.set("X-Target-Environment", keys.targetEnvironment());
                        h.set("Ocp-Apim-Subscription-Key", keys.subscriptionKey());
                    })
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
            return ProviderResult.pending(reference);
        } catch (RestClientResponseException e) {
            HttpStatusCode status = e.getStatusCode();
            if (status.value() == 409) {
                // This reference was already received: the payment exists, find out how it ends.
                return ProviderResult.pending(reference);
            }
            if (status.is5xxServerError()) {
                throw e; // unknown: stays pending and is checked
            }
            if (status.value() == 401 || status.value() == 403) {
                tokens.remove(keys.cacheKey());
                log.error("MTN MoMo refused the keys for payment {} ({}): {}", payment.getId(), status,
                        e.getResponseBodyAsString());
                return ProviderResult.failed(reference, PaymentFailureCode.PROVIDER_ERROR);
            }
            log.warn("MTN MoMo refused payment {} ({}): {}", payment.getId(), status, e.getResponseBodyAsString());
            return ProviderResult.failed(reference, failureCode(reasonOf(e)));
        }
    }

    @Override
    public ProviderResult check(Payment payment, ProviderCredentials credentials) {
        String reference = payment.getProviderReference();
        if (reference == null) {
            return ProviderResult.pending(null); // never reached MTN; it expires
        }
        Keys keys = keys(credentials);
        Map<?, ?> answer;
        try {
            answer = http.get().uri(keys.baseUrl() + "/collection/v1_0/requesttopay/{reference}", reference)
                    .headers(h -> {
                        h.setBearerAuth(token(keys));
                        h.set("X-Target-Environment", keys.targetEnvironment());
                        h.set("Ocp-Apim-Subscription-Key", keys.subscriptionKey());
                    })
                    .retrieve()
                    .body(Map.class);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 404) {
                return ProviderResult.pending(reference); // not (yet) known to MTN; it expires if never found
            }
            if (e.getStatusCode().value() == 401 || e.getStatusCode().value() == 403) {
                tokens.remove(keys.cacheKey());
            }
            throw e;
        }
        String status = answer == null ? null : String.valueOf(answer.get("status"));
        if ("SUCCESSFUL".equals(status)) {
            return ProviderResult.succeeded(reference);
        }
        if ("FAILED".equals(status) || "REJECTED".equals(status) || "TIMEOUT".equals(status)) {
            String reason = reasonOf(answer.get("reason"));
            log.info("MTN MoMo payment {} failed: {}", payment.getId(), reason);
            return ProviderResult.failed(reference, "TIMEOUT".equals(status) ? PaymentFailureCode.EXPIRED
                    : failureCode(reason));
        }
        return ProviderResult.pending(reference);
    }

    @Override
    public @Nullable String test(ProviderCredentials credentials) {
        Keys keys;
        try {
            keys = keys(credentials);
        } catch (IllegalStateException e) {
            return e.getMessage();
        }
        tokens.remove(keys.cacheKey());
        try {
            token(keys);
            return null;
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            String said = said(e);
            log.warn("MTN MoMo key test refused ({}): body [{}] headers {}; {}", status, e.getResponseBodyAsString(),
                    e.getResponseHeaders(), diagnose(keys));
            if (status == 401) {
                return "MTN refused the subscription key, API user or API key (401" + said + ")";
            }
            if (status == 500 && said.contains("login_failed")) {
                return "MTN did not accept this API user and API key together (" + said.strip() + ")";
            }
            return "MTN answered " + status + said + "; check the address, target environment and keys";
        } catch (RestClientException e) {
            return "MTN could not be reached: " + e.getClass().getSimpleName();
        }
    }

    /** The keys, refused when their address is no longer one MTN's allowed ones. */
    private Keys keys(ProviderCredentials credentials) {
        Keys keys = Keys.of(credentials);
        if (!baseUrls.contains(keys.baseUrl())) {
            throw new IllegalStateException("MTN MoMo address " + keys.baseUrl() + " is not allowed; choose one of "
                    + baseUrls);
        }
        return keys;
    }

    /** A cached access token for these keys, or a new one. */
    private String token(Keys keys) {
        Token cached = tokens.get(keys.cacheKey());
        if (cached != null && Instant.now().isBefore(cached.renewAt())) {
            return cached.value();
        }
        Map<?, ?> answer = requestToken(keys);
        Object value = answer == null ? null : answer.get("access_token");
        if (value == null) {
            throw new IllegalStateException("MTN MoMo answered the token request without a token");
        }
        long expiresIn = answer.get("expires_in") instanceof Number n ? n.longValue() : 3600;
        Token token = new Token(value.toString(),
                Instant.now().plusSeconds(Math.max(30, expiresIn - TOKEN_MARGIN_SECONDS)));
        tokens.put(keys.cacheKey(), token);
        return token.value();
    }

    /**
     * {@code POST /collection/token/} with exactly what MTN documents for it:
     * Basic auth and the subscription key, an empty body, nothing else. Sent
     * straight through the JDK client: from Heroku, MTN answered 400 (empty
     * body) to the same request with the extra headers Spring's clients add
     * (compression, content type, target environment).
     */
    private Map<?, ?> requestToken(Keys keys) {
        String basic = Base64.getEncoder().encodeToString(
                (keys.apiUser() + ":" + keys.apiKey()).getBytes(StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(URI.create(keys.baseUrl() + "/collection/token/"))
                .timeout(readTimeout)
                .header("Authorization", "Basic " + basic)
                .header("Ocp-Apim-Subscription-Key", keys.subscriptionKey())
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        HttpResponse<byte[]> answer;
        try {
            answer = jdk.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException e) {
            throw new ResourceAccessException("MTN MoMo token request failed: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResourceAccessException("MTN MoMo token request interrupted");
        }
        int status = answer.statusCode();
        if (status / 100 != 2) {
            HttpHeaders headers = new HttpHeaders();
            answer.headers().map().forEach(headers::addAll);
            HttpStatusCode code = HttpStatusCode.valueOf(status);
            throw code.is5xxServerError()
                    ? HttpServerErrorException.create("MTN MoMo token request failed", code, "", headers,
                            answer.body(), StandardCharsets.UTF_8)
                    : HttpClientErrorException.create("MTN MoMo token request refused", code, "", headers,
                            answer.body(), StandardCharsets.UTF_8);
        }
        return json.readValue(answer.body(), Map.class);
    }

    /** The amount in major units, as MTN takes it ("1500" RWF, "15.00" EUR). */
    static String amount(Payment payment) {
        int digits = Math.max(0, Currency.getInstance(payment.getCurrency()).getDefaultFractionDigits());
        return BigDecimal.valueOf(payment.getAmountMinor(), digits).toPlainString();
    }

    /** The phone number as MTN takes it: digits only, country code first. */
    static String msisdn(String payer) {
        return payer == null ? "" : payer.replaceAll("\\D", "");
    }

    static PaymentFailureCode failureCode(@Nullable String reason) {
        if (reason == null) {
            return PaymentFailureCode.PROVIDER_ERROR;
        }
        if ("NOT_ENOUGH_FUNDS".equals(reason)) {
            return PaymentFailureCode.INSUFFICIENT_FUNDS;
        }
        if (PAYER_INVALID.contains(reason)) {
            return PaymentFailureCode.PAYER_INVALID;
        }
        if (LIMIT.contains(reason)) {
            return PaymentFailureCode.LIMIT_EXCEEDED;
        }
        if (DECLINED.contains(reason)) {
            return PaymentFailureCode.DECLINED;
        }
        if (EXPIRED.contains(reason)) {
            return PaymentFailureCode.EXPIRED;
        }
        return PaymentFailureCode.PROVIDER_ERROR;
    }

    /** MTN's reason: a plain code, or an object with a {@code code}. */
    static @Nullable String reasonOf(@Nullable Object reason) {
        if (reason instanceof Map<?, ?> map) {
            Object code = map.get("code");
            return code == null ? null : code.toString();
        }
        return reason == null ? null : reason.toString();
    }

    private static @Nullable String reasonOf(RestClientResponseException e) {
        try {
            Map<?, ?> body = e.getResponseBodyAs(Map.class);
            return body == null ? null : reasonOf(body.get("code"));
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    /**
     * What a refused key test sent, safe to log: each key only as its length and
     * the start of its SHA-256 (to compare with keys known to work), the Java
     * runtime, and the addresses MTN's host resolved to.
     */
    private static String diagnose(Keys keys) {
        StringBuilder d = new StringBuilder();
        d.append("java=").append(System.getProperty("java.vendor")).append(' ')
                .append(System.getProperty("java.version"));
        d.append(" subscriptionKey=").append(fingerprint(keys.subscriptionKey()));
        d.append(" apiUser=").append(fingerprint(keys.apiUser()));
        d.append(" apiKey=").append(fingerprint(keys.apiKey()));
        d.append(" targetEnvironment=").append(keys.targetEnvironment());
        try {
            java.net.URI uri = java.net.URI.create(keys.baseUrl());
            d.append(" resolved=").append(java.util.Arrays.toString(java.net.InetAddress.getAllByName(uri.getHost())));
        } catch (java.io.IOException | RuntimeException e) {
            d.append(" resolved=").append(e.getClass().getSimpleName());
        }
        return d.toString();
    }

    private static String fingerprint(String value) {
        return value.length() + "/" + Hashes.sha256Hex(value).substring(0, 8);
    }

    /** MTN's short error code or message, for the person testing keys; never more than 120 characters. */
    private static String said(RestClientResponseException e) {
        String body = e.getResponseBodyAsString();
        if (body.isBlank()) {
            return "";
        }
        String said = body.replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").strip();
        return ": " + (said.length() > 120 ? said.substring(0, 120) + "…" : said);
    }

    private static String text(@Nullable String value, String fallback) {
        String text = value == null || value.isBlank() ? fallback : value.strip();
        return text.length() > 160 ? text.substring(0, 160) : text;
    }

    /**
     * Spring's client over the JDK one (HTTP/1.1, no redirects), without
     * compression: requests to MTN carry only the headers they need.
     */
    private static RestClient client(RestClient.Builder builder, HttpClient jdk, Duration readTimeout) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(jdk);
        factory.setReadTimeout(readTimeout);
        factory.enableCompression(false);
        return builder.clone().requestFactory(factory).build();
    }

    private record Token(String value, Instant renewAt) {
    }

    /** The keys of one charge; checked when saved, read defensively here. */
    private record Keys(String baseUrl, String targetEnvironment, String subscriptionKey, String apiUser,
                        String apiKey) {

        static Keys of(ProviderCredentials credentials) {
            Map<String, String> v = credentials.values();
            return new Keys(strip(require(v, BASE_URL)), require(v, TARGET_ENVIRONMENT), require(v, SUBSCRIPTION_KEY),
                    require(v, API_USER), require(v, API_KEY));
        }

        boolean sandbox() {
            return SANDBOX_ENVIRONMENT.equals(targetEnvironment);
        }

        /** Tokens are per set of keys; the key is a hash, never the secrets themselves. */
        String cacheKey() {
            return Hashes.sha256Base64(String.join("\n", baseUrl, targetEnvironment, subscriptionKey, apiUser,
                    apiKey));
        }

        private static String require(Map<String, String> values, String key) {
            String value = values.get(key);
            if (value == null || value.isBlank()) {
                throw new IllegalStateException("MTN MoMo key " + key + " is not set");
            }
            return value.strip();
        }

        private static String strip(String url) {
            return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        }

        @Override
        public String toString() {
            return "Keys[baseUrl=" + baseUrl + ", targetEnvironment=" + targetEnvironment + ", <redacted>]";
        }
    }
}

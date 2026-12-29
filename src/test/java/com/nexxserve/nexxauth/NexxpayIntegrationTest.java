package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.entity.NotificationDelivery;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.NotificationStatus;
import com.nexxserve.nexxauth.entity.OrganisationPaymentMethod;
import com.nexxserve.nexxauth.entity.Payment;
import com.nexxserve.nexxauth.entity.PaymentEventSource;
import com.nexxserve.nexxauth.entity.PaymentFailureCode;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.entity.PaymentStatus;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.nexxserve.nexxauth.entity.VerificationPurpose;
import com.nexxserve.nexxauth.entity.WebhookDelivery;
import com.nexxserve.nexxauth.repository.NotificationDeliveryRepository;
import com.nexxserve.nexxauth.repository.OrganisationPaymentMethodRepository;
import com.nexxserve.nexxauth.repository.OrganisationRepository;
import com.nexxserve.nexxauth.repository.PaymentRepository;
import com.nexxserve.nexxauth.repository.WebhookDeliveryRepository;
import com.nexxserve.nexxauth.service.payment.PaymentStatusChecker;
import com.nexxserve.nexxauth.service.payment.PaymentTracker;
import com.nexxserve.nexxauth.service.payment.ProviderResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * NexxPay core in sandbox mode (the test profile offers MOMO and AIRTEL_MONEY,
 * not CARD): the operator → platform → tenant chain, BYOK credentials, and
 * payments created by the tenant's backend.
 */
@SpringBootTest
@AutoConfigureMockMvc
class NexxpayIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganisationPaymentMethodRepository tenantMethods;

    @Autowired
    private PaymentRepository payments;

    @Autowired
    private PaymentStatusChecker checker;

    @Autowired
    private PaymentTracker tracker;

    @Autowired
    private OrganisationRepository organisations;

    @Autowired
    private com.nexxserve.nexxauth.repository.WebhookEndpointRepository webhookEndpoints;

    @Autowired
    private NotificationDeliveryRepository notifications;

    @Autowired
    private WebhookDeliveryRepository webhookDeliveries;

    @Autowired
    private com.nexxserve.nexxauth.repository.NexxpayProviderAccountRepository providerAccounts;

    @Autowired
    private com.nexxserve.nexxauth.repository.SystemOwnerRepository systemOwners;

    @Autowired
    private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    /** The system owner offers mobile money (not cards); in sandbox no keys are needed. */
    @org.junit.jupiter.api.BeforeEach
    void offerMobileMoney() {
        for (PaymentMethod method : List.of(PaymentMethod.MOMO, PaymentMethod.AIRTEL_MONEY)) {
            var row = providerAccounts.findByMethod(method)
                    .orElseGet(() -> new com.nexxserve.nexxauth.entity.NexxpayProviderAccount(method));
            row.setOffered(true);
            providerAccounts.save(row);
        }
        providerAccounts.findByMethod(PaymentMethod.CARD).ifPresent(row -> {
            row.setOffered(false);
            providerAccounts.save(row);
        });
    }

    @Test
    void methodsFlowFromOperatorToPlatformToTenant() throws Exception {
        Fixture f = fixture("pay-chain");
        mockMvc.perform(withBoss(get("/pay-chain/services/nexxpay/config"), f))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sandbox").value(true))
                .andExpect(jsonPath("$.methods[0].method").value("MOMO"))
                .andExpect(jsonPath("$.methods[0].offered").value(true))
                .andExpect(jsonPath("$.methods[0].enabled").value(false))
                .andExpect(jsonPath("$.methods[2].method").value("CARD"))
                .andExpect(jsonPath("$.methods[2].offered").value(false));

        // The operator does not offer cards; the tenant cannot use a method its platform has off.
        platformMethod(f, "CARD", true, false).andExpect(status().isConflict());
        tenantMethod(f, "MOMO", true, "MANAGED").andExpect(status().isConflict());

        platformMethod(f, "MOMO", true, false).andExpect(status().isOk());
        tenantMethod(f, "MOMO", true, "BYOK").andExpect(status().isConflict());
        tenantMethod(f, "MOMO", true, "MANAGED")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ready").value(true));

        // Turning it off at the platform takes it away from the tenant too.
        platformMethod(f, "MOMO", false, false).andExpect(status().isOk());
        mockMvc.perform(withBoss(get(f.orgPath() + "/nexxpay/config"), f))
                .andExpect(jsonPath("$.methods[0].available").value(false))
                .andExpect(jsonPath("$.methods[0].ready").value(false));
        pay(f, f.server(), Map.of("method", "MOMO", "amount", 1000, "currency", "RWF",
                "payer", "+250788123456"), null)
                .andExpect(status().isConflict());
    }

    @Test
    void byokCredentialsFollowTheProvidersFieldsAreSealedAndNeverReturned() throws Exception {
        Fixture f = fixture("pay-byok");
        platformMethod(f, "MOMO", true, true).andExpect(status().isOk());
        tenantMethod(f, "MOMO", true, "BYOK")
                .andExpect(jsonPath("$.ready").value(false))
                .andExpect(jsonPath("$.provider.id").value("mtn-momo"))
                .andExpect(jsonPath("$.provider.fields[?(@.key == 'apiKey')].secret").value(true));

        // Only the provider's fields, all required ones, in their format.
        credentials(f, "MOMO", Map.of("clientId", "id-1")).andExpect(status().isBadRequest());
        credentials(f, "MOMO", Map.of("apiKey", "s3cr3tvalue000000")).andExpect(status().isBadRequest());
        credentials(f, "MOMO", Map.of("subscriptionKey", "subkey0000000000", "apiUser", "user:with-colon",
                "apiKey", "s3cr3tvalue000000")).andExpect(status().isBadRequest());
        credentials(f, "MOMO", Map.of("subscriptionKey", "subkey0000000000", "apiKey", "s3cr3tvalue000000",
                        "apiUser", "0b9f5c2e-6f0a-4f43-9d2b-1d9a1c7c2a11", "baseUrl", "https://evil.example"))
                .andExpect(status().isBadRequest());
        credentials(f, "MOMO", Map.of("subscriptionKey", "subkey0000000000", "apiKey", "s3cr3tvalue000000",
                        "apiUser", "0b9f5c2e-6f0a-4f43-9d2b-1d9a1c7c2a11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.credentialsSet").value(true))
                .andExpect(jsonPath("$.ready").value(true))
                .andExpect(content().string(not(containsString("s3cr3tvalue"))));
        OrganisationPaymentMethod row = tenantMethods
                .findByOrganisationIdAndMethod(f.orgId(), PaymentMethod.MOMO).orElseThrow();
        assertThat(row.getCredentialsCiphertext()).doesNotContain("s3cr3tvalue");
        // A blank secret keeps the saved one.
        credentials(f, "MOMO", Map.of("apiKey", "", "targetEnvironment", "mtnrwanda")).andExpect(status().isOk());

        pay(f, f.server(), Map.of("method", "MOMO", "amount", 500, "currency", "RWF",
                "payer", "+250788123456"), null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mode").value("BYOK"));

        // Once the platform withdraws BYOK, the tenant's BYOK method stops working.
        platformMethod(f, "MOMO", true, false).andExpect(status().isOk());
        pay(f, f.server(), Map.of("method", "MOMO", "amount", 500, "currency", "RWF",
                "payer", "+250788123456"), null)
                .andExpect(status().isConflict());

        mockMvc.perform(withBoss(delete(f.orgPath() + "/nexxpay/methods/MOMO/credentials"), f))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.credentialsSet").value(false));
    }

    @Test
    void ratesAreTheOwnersAndEachPaymentKeepsItsCharges() throws Exception {
        String owner = "Bearer " + SystemOwnerAccess.signIn(mockMvc, objectMapper, systemOwners, passwordEncoder,
                "rates.owner@nexx.io");
        Fixture three = fixture("pay-rate-a");
        Fixture standard = fixture("pay-rate-b");
        // MTN charges 2.5 %; platforms pay 3 % unless the owner says otherwise.
        mockMvc.perform(put("/system/services/nexxpay/methods/MOMO/rates").header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("providerRateBps", 250, "defaultRateBps", 300))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.providerRateBps").value(250))
                .andExpect(jsonPath("$.defaultRateBps").value(300));
        mockMvc.perform(put("/system/services/nexxpay/platforms/pay-rate-a/methods/MOMO/rate")
                        .header("Authorization", owner).contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("rateBps", 400))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rateBps").value(400))
                .andExpect(jsonPath("$.marginBps").value(150));
        mockMvc.perform(put("/system/services/nexxpay/methods/MOMO/rates").header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("providerRateBps", 250, "defaultRateBps", 10_001))))
                .andExpect(status().isBadRequest());

        // A platform sees its rate and cannot change it, neither through its own endpoint
        // nor through the owner's.
        platformMethod(three, "MOMO", true, false).andExpect(status().isOk())
                .andExpect(jsonPath("$.rateBps").value(400));
        mockMvc.perform(withBoss(put("/pay-rate-a/services/nexxpay/methods/MOMO"), three)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("enabled", true, "allowByok", false, "rateBps", 0))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rateBps").value(400));
        mockMvc.perform(withBoss(put("/system/services/nexxpay/platforms/pay-rate-a/methods/MOMO/rate"), three)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("rateBps", 0))))
                .andExpect(status().isUnauthorized());
        platformMethod(standard, "MOMO", true, false).andExpect(jsonPath("$.rateBps").value(300));
        tenantMethod(three, "MOMO", true, "MANAGED").andExpect(status().isOk());
        tenantMethod(standard, "MOMO", true, "MANAGED").andExpect(status().isOk());

        long first = idOf(pay(three, three.server(), Map.of("method", "MOMO", "amount", 10_000, "currency", "RWF",
                "payer", "+250788123456", "reference", "rate-a-1"), null).andExpect(status().isCreated()));
        pay(standard, standard.server(), Map.of("method", "MOMO", "amount", 5_000, "currency", "RWF",
                "payer", "+250788654321"), null).andExpect(status().isCreated());
        Payment kept = payments.findById(first).orElseThrow();
        assertThat(kept.getFeeRateBps()).isEqualTo(400);
        assertThat(kept.getFeeMinor()).isEqualTo(400);
        assertThat(kept.getProviderFeeMinor()).isEqualTo(250);
        assertThat(kept.getNetMinor()).isEqualTo(9_600);
        assertThat(kept.getProvider()).isEqualTo("sandbox");

        // A later rate change does not rewrite it.
        mockMvc.perform(put("/system/services/nexxpay/platforms/pay-rate-a/methods/MOMO/rate")
                        .header("Authorization", owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rateBps\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rateBps").value(300))
                .andExpect(jsonPath("$.customRateBps").doesNotExist());
        assertThat(payments.findById(first).orElseThrow().getFeeMinor()).isEqualTo(400);

        // The owner sees every payment, with its platform, sink and charges.
        mockMvc.perform(get("/system/services/nexxpay/payments").header("Authorization", owner)
                        .param("platform", "pay-rate-a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].platformSlug").value("pay-rate-a"))
                .andExpect(jsonPath("$.content[0].sink").value("NEXXPAY"))
                .andExpect(jsonPath("$.content[0].provider").value("sandbox"))
                .andExpect(jsonPath("$.content[0].feeMinor").value(400))
                .andExpect(jsonPath("$.content[0].marginMinor").value(150))
                .andExpect(jsonPath("$.content[0].netMinor").value(9_600))
                .andExpect(jsonPath("$.content[0].payer").value(not(containsString("788123"))));
        mockMvc.perform(get("/system/services/nexxpay/payments/summary").header("Authorization", owner)
                        .param("groupBy", "PLATFORM").param("sandbox", "true").param("zone", "Africa/Kigali"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.zone").value("Africa/Kigali"))
                .andExpect(jsonPath("$.rows[?(@.key == 'pay-rate-a')].owedMinor").value(9_600))
                .andExpect(jsonPath("$.rows[?(@.key == 'pay-rate-a')].marginMinor").value(150))
                .andExpect(jsonPath("$.rows[?(@.key == 'pay-rate-b')].feeMinor").value(150))
                .andExpect(jsonPath("$.rows[?(@.key == 'pay-rate-b')].owedMinor").value(4_850));
        mockMvc.perform(get("/system/services/nexxpay/payments/" + first + "/events").header("Authorization", owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("PENDING"));
        // Only the owner reads it.
        mockMvc.perform(withBoss(get("/system/services/nexxpay/payments"), three))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void ownKeysNeedAnIntegratedProvider() throws Exception {
        Fixture f = fixture("pay-noprov");
        platformMethod(f, "AIRTEL_MONEY", true, true).andExpect(status().isOk());
        credentials(f, "AIRTEL_MONEY", Map.of("clientId", "id-1")).andExpect(status().isConflict());
    }

    @Test
    void serverClientPaysIdempotentlyInTheSandbox() throws Exception {
        Fixture f = fixture("pay-run");
        platformMethod(f, "MOMO", true, false).andExpect(status().isOk());
        tenantMethod(f, "MOMO", true, "MANAGED").andExpect(status().isOk());
        Map<String, Object> body = Map.of("method", "MOMO", "amount", 1500, "currency", "RWF",
                "payer", "+250 788 123 456", "reference", "order-42");

        MvcResult first = pay(f, f.server(), body, "order-42-try")
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", containsString("/payments/")))
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.payer").value("+250788123456"))
                .andExpect(jsonPath("$.sandbox").value(true))
                .andExpect(jsonPath("$.completedAt").isNotEmpty())
                .andExpect(jsonPath("$.providerReference").doesNotExist())
                .andExpect(content().string(not(containsString("sbx_"))))
                .andExpect(jsonPath("$.requestedBy").value("client:Backend"))
                .andReturn();
        long id = objectMapper.readTree(first.getResponse().getContentAsString()).get("id").asLong();

        // A retry with the same key returns the same payment; a different payment under it is refused.
        pay(f, f.server(), body, "order-42-try")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id));
        Map<String, Object> other = new HashMap<>(body);
        other.put("amount", 9999);
        pay(f, f.server(), other, "order-42-try").andExpect(status().isConflict());
        Map<String, Object> otherPayer = new HashMap<>(body);
        otherPayer.put("payer", "+250788999888");
        pay(f, f.server(), otherPayer, "order-42-try").andExpect(status().isConflict());

        // A backend must send a key: its network retries must never charge twice.
        mockMvc.perform(post("/pay-run/organisations/payments")
                        .header("X-Client-Id", f.server().clientKey())
                        .header("Authorization", bearer(f.server().token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andExpect(status().isBadRequest());

        // The sandbox declines payers ending in 0000: the payment exists (201), its status says why.
        pay(f, f.server(), Map.of("method", "MOMO", "amount", 100, "currency", "RWF",
                "payer", "+250788120000"), null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failureCode").value("DECLINED"))
                .andExpect(jsonPath("$.failureReason").value("The payer declined the payment"));

        mockMvc.perform(get("/pay-run/organisations/payments/" + id)
                        .header("X-Client-Id", f.server().clientKey())
                        .header("Authorization", bearer(f.server().token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reference").value("order-42"));
        mockMvc.perform(withBoss(get(f.orgPath() + "/payments"), f))
                .andExpect(jsonPath("$.content.length()").value(2));
    }

    @Test
    void pendingPaymentsAreSettledByStatusChecksOrExpire() throws Exception {
        Fixture f = fixture("pay-track");
        platformMethod(f, "MOMO", true, false).andExpect(status().isOk());
        tenantMethod(f, "MOMO", true, "MANAGED").andExpect(status().isOk());
        Organisation org = organisations.findById(f.orgId()).orElseThrow();
        TestTenants.endpoint(webhookEndpoints, org, "https://93.184.216.34/hooks");

        // Payers ending in 1111 approve later; 2222 never answer.
        Map<String, Object> slow = Map.of("method", "MOMO", "amount", 700, "currency", "RWF",
                "payer", "+250788121111");
        long approved = idOf(pay(f, f.server(), slow, "slow-1")
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", containsString("/payments/")))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.completedAt").doesNotExist()));
        pay(f, f.server(), slow, "slow-1").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));
        long silent = idOf(pay(f, f.server(), Map.of("method", "MOMO", "amount", 800, "currency", "RWF",
                "payer", "+250788122222"), null).andExpect(status().isAccepted()));
        Payment stale = payments.findById(approved).orElseThrow();

        Instant now = Instant.now();
        checker.checkDue(now.plus(Duration.ofMinutes(1)));
        readPayment(f, approved)
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.completedAt").isNotEmpty());
        readPayment(f, silent).andExpect(jsonPath("$.status").value("PENDING"));

        checker.checkDue(now.plus(Duration.ofHours(1)));
        readPayment(f, silent)
                .andExpect(jsonPath("$.status").value("EXPIRED"))
                .andExpect(jsonPath("$.failureCode").value("EXPIRED"));

        // A late, conflicting answer for a settled payment changes nothing.
        Payment kept = tracker.apply(stale, ProviderResult.failed(null, PaymentFailureCode.DECLINED),
                PaymentEventSource.PROVIDER, now);
        assertThat(kept.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(kept.isNeedsReview()).isFalse();

        // A success after the payment expired keeps EXPIRED but flags it for a refund or reconciliation.
        Payment staleSilent = payments.findById(silent).orElseThrow();
        Payment late = tracker.apply(staleSilent, ProviderResult.succeeded(null), PaymentEventSource.PROVIDER, now);
        assertThat(late.getStatus()).isEqualTo(PaymentStatus.EXPIRED);
        assertThat(late.isNeedsReview()).isTrue();
        readPayment(f, silent).andExpect(jsonPath("$.needsReview").value(true));
        mockMvc.perform(withBoss(get(f.orgPath() + "/payments").param("needsReview", "true"), f))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(silent));
        mockMvc.perform(withBoss(get(f.orgPath() + "/payments/" + silent + "/events"), f))
                .andExpect(jsonPath("$[2].status").value("SUCCEEDED"))
                .andExpect(jsonPath("$[2].message").value(containsString("refund or reconcile")));

        // Once refunded or reconciled, the tenant clears the flag, with a note in the history.
        String note = "{\"note\":\"Refunded via MoMo ref R-1\"}";
        mockMvc.perform(withBoss(post(f.orgPath() + "/payments/" + approved + "/review"), f)
                        .contentType(MediaType.APPLICATION_JSON).content(note))
                .andExpect(status().isConflict());
        mockMvc.perform(withBoss(post(f.orgPath() + "/payments/" + silent + "/review"), f)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\" \"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(withBoss(post(f.orgPath() + "/payments/" + silent + "/review"), f)
                        .contentType(MediaType.APPLICATION_JSON).content(note))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.needsReview").value(false))
                .andExpect(jsonPath("$.status").value("EXPIRED"));
        mockMvc.perform(withBoss(get(f.orgPath() + "/payments/" + silent + "/events"), f))
                .andExpect(jsonPath("$[3].message").value(containsString("Refunded via MoMo ref R-1")));

        // Every outcome is queued for the tenant's own receiver.
        List<WebhookDelivery> queued = webhookDeliveries.findByOrganisationIdOrderByCreatedAtDesc(f.orgId(),
                PageRequest.of(0, 10));
        assertThat(queued).extracting(WebhookDelivery::getEvent)
                .contains("PAYMENT_SUCCEEDED", "PAYMENT_EXPIRED", "PAYMENT_NEEDS_REVIEW", "PAYMENT_REVIEWED");
        assertThat(queued).allMatch(d -> !d.isSharedReceiverAllowed());
        webhookDeliveries.deleteAll(queued);

        mockMvc.perform(withBoss(get(f.orgPath() + "/payments/" + approved + "/events"), f))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andExpect(jsonPath("$[0].source").value("API"))
                .andExpect(jsonPath("$[1].status").value("SUCCEEDED"))
                .andExpect(jsonPath("$[1].source").value("STATUS_CHECK"));
        mockMvc.perform(withBoss(get(f.orgPath() + "/payments").param("status", "EXPIRED"), f))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(silent));
        mockMvc.perform(withBoss(get(f.orgPath() + "/payments").param("status", "LOST"), f))
                .andExpect(status().isBadRequest());
    }

    @Test
    void paymentsAreValidatedAndLimitedToTheTenantsBackend() throws Exception {
        Fixture f = fixture("pay-guard");
        platformMethod(f, "MOMO", true, false).andExpect(status().isOk());
        tenantMethod(f, "MOMO", true, "MANAGED").andExpect(status().isOk());
        Map<String, Object> valid = Map.of("method", "MOMO", "amount", 100, "currency", "RWF",
                "payer", "+250788123456");

        pay(f, f.server(), Map.of("method", "MOMO", "amount", 100, "currency", "RWF"), null)
                .andExpect(status().isBadRequest());
        pay(f, f.server(), Map.of("method", "MOMO", "amount", 100, "currency", "EUR",
                "payer", "+250788123456"), null)
                .andExpect(status().isBadRequest());
        pay(f, f.server(), Map.of("method", "MOMO", "amount", 0, "currency", "RWF",
                "payer", "+250788123456"), null)
                .andExpect(status().isBadRequest());
        pay(f, f.server(), valid, "bad key!").andExpect(status().isBadRequest());

        // A token-holding mobile app may not create payments, nor may another tenant's backend.
        pay(f, f.app(), valid, null).andExpect(status().isForbidden());
        Fixture other = fixture("pay-other");
        mockMvc.perform(post("/pay-guard/organisations/" + f.orgId() + "/payments")
                        .header("X-Client-Id", other.server().clientKey())
                        .header("Authorization", bearer(other.server().token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(valid)))
                .andExpect(status().isForbidden());

        // Clients never see or change the payment setup.
        mockMvc.perform(get("/pay-guard/organisations/nexxpay/config")
                        .header("X-Client-Id", f.server().clientKey())
                        .header("Authorization", bearer(f.server().token())))
                .andExpect(status().isForbidden());
    }

    @Test
    void tenantsOnlyEverSeeTheirOwnPaymentsAndNotifications() throws Exception {
        Fixture a = fixture("pay-iso-a");
        platformMethod(a, "MOMO", true, false).andExpect(status().isOk());
        tenantMethod(a, "MOMO", true, "MANAGED").andExpect(status().isOk());
        long payment = idOf(pay(a, a.server(), Map.of("method", "MOMO", "amount", 300, "currency", "RWF",
                "payer", "+250788123456"), null).andExpect(status().isCreated()));
        long notification = notificationFor(a.orgId());
        String paths = a.orgPath();

        // Another tenant on the same platform, through its own backend.
        Tenant neighbour = tenant(a.slug(), a.boss(), "pay-iso-a-next");
        Client next = neighbour.server();
        asClient(get("/pay-iso-a/organisations/payments/" + payment), next).andExpect(status().isNotFound());
        asClient(get("/pay-iso-a/organisations/payments/" + payment + "/events"), next)
                .andExpect(status().isNotFound());
        asClient(get("/pay-iso-a/organisations/payments"), next)
                .andExpect(jsonPath("$.content.length()").value(0));
        asClient(get("/pay-iso-a/organisations/notifications/" + notification), next)
                .andExpect(status().isNotFound());
        asClient(get("/pay-iso-a/organisations/notifications"), next)
                .andExpect(jsonPath("$.content.length()").value(0));
        for (String path : List.of("/payments", "/payments/" + payment, "/payments/" + payment + "/events",
                "/notifications", "/notifications/" + notification)) {
            asClient(get(paths + path), next).andExpect(status().isForbidden());
        }

        // A tenant on another platform: neither its console nor its backend gets in.
        Fixture b = fixture("pay-iso-b");
        for (String path : List.of("/payments/" + payment, "/notifications/" + notification)) {
            mockMvc.perform(withBoss(get(paths + path), b)).andExpect(status().isForbidden());
            mockMvc.perform(withBoss(get("/pay-iso-b/organisations/" + a.orgId() + path), b))
                    .andExpect(status().isNotFound());
            asClient(get("/pay-iso-b/organisations/" + a.orgId() + path), b.server()).andExpect(status().isNotFound());
            // A client is refused outright on a platform it does not belong to.
            asClient(get(paths + path), b.server()).andExpect(status().isForbidden());
        }

        // The owner still sees both.
        asClient(get("/pay-iso-a/organisations/payments/" + payment), a.server()).andExpect(status().isOk());
        asClient(get("/pay-iso-a/organisations/notifications/" + notification), a.server()).andExpect(status().isOk());
    }

    @Test
    void aTenantOverItsPaymentBudgetIsToldWhenToRetry() throws Exception {
        Fixture f = fixture("pay-limit");
        platformMethod(f, "MOMO", true, false).andExpect(status().isOk());
        tenantMethod(f, "MOMO", true, "MANAGED").andExpect(status().isOk());
        Map<String, Object> body = Map.of("method", "MOMO", "amount", 10, "currency", "RWF",
                "payer", "+250788123456");
        MvcResult last = null;
        for (int i = 0; i < 61; i++) {
            last = pay(f, f.server(), body, null).andReturn();
        }
        assertThat(last.getResponse().getStatus()).isEqualTo(429);
        assertThat(last.getResponse().getHeader("Retry-After")).matches("\\d+");
    }

    @Test
    void readOnlyMembersSeeButDoNotChangePaymentSetup() throws Exception {
        Fixture f = fixture("pay-ro");
        MvcResult viewer = PlatformSignup.addMember(mockMvc, objectMapper, f.boss(), "pay-ro",
                Map.of("firstName", "V", "lastName", "W", "email", "pay-viewer@nexx.io", "password", "password1"),
                "READ_ONLY");
        String token = PlatformSignup.accessToken(objectMapper, viewer);
        mockMvc.perform(get("/pay-ro/services/nexxpay/config").header("Authorization", bearer(token)))
                .andExpect(status().isOk());
        mockMvc.perform(put("/pay-ro/services/nexxpay/methods/MOMO").header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("enabled", true, "allowByok", false))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(f.orgPath() + "/nexxpay/config").header("Authorization", bearer(token)))
                .andExpect(status().isOk());
        mockMvc.perform(put(f.orgPath() + "/nexxpay/methods/MOMO").header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("enabled", false, "mode", "MANAGED"))))
                .andExpect(status().isForbidden());
    }

    private record Client(String clientKey, String token) {
    }

    private record Fixture(String slug, String boss, long orgId, Client server, Client app) {
        String orgPath() {
            return "/" + slug + "/organisations/" + orgId;
        }
    }

    private record Tenant(long orgId, Client server, Client app) {
    }

    private Fixture fixture(String slug) throws Exception {
        String boss = PlatformSignup.accessToken(objectMapper, PlatformSignup.register(mockMvc, objectMapper, Map.of(
                        "firstName", "F", "lastName", "L", "email", slug + "@nexx.io", "password", "password1",
                        "platformName", "Platform " + slug, "platformSlug", slug))
                .andExpect(status().isCreated()).andReturn());
        Tenant tenant = tenant(slug, boss, slug + "-shop");
        return new Fixture(slug, boss, tenant.orgId(), tenant.server(), tenant.app());
    }

    /** A new organisation on the platform, with a backend and an app client. */
    private Tenant tenant(String slug, String boss, String orgSlug) throws Exception {
        MvcResult org = mockMvc.perform(post("/" + slug + "/organisations")
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", orgSlug, "slug", orgSlug))))
                .andExpect(status().isCreated()).andReturn();
        long orgId = objectMapper.readTree(org.getResponse().getContentAsString()).get("id").asLong();
        String clients = "/" + slug + "/organisations/" + orgId + "/clients";
        return new Tenant(orgId, client(boss, clients, "Backend", "SERVER"), client(boss, clients, "Phone", "ANDROID"));
    }

    /** A sent-code record for the organisation, as the verification flow writes it. */
    private long notificationFor(long orgId) {
        NotificationDelivery delivery = new NotificationDelivery();
        delivery.setOrganisation(organisations.findById(orgId).orElseThrow());
        delivery.setPurpose(VerificationPurpose.LOGIN_OTP);
        delivery.setChannel(VerificationChannel.EMAIL);
        delivery.setDelivery(VerificationDelivery.OTP);
        delivery.setRecipient("owner@example.com");
        delivery.setStatus(NotificationStatus.SENT);
        return notifications.save(delivery).getId();
    }

    private ResultActions asClient(MockHttpServletRequestBuilder request, Client client) throws Exception {
        return mockMvc.perform(request.header("X-Client-Id", client.clientKey())
                .header("Authorization", bearer(client.token())));
    }

    private static final List<String> ALL_SERVICES = List.of("USERS", "PAYMENTS", "NOTIFICATIONS", "WEBHOOKS");

    private Client client(String boss, String clients, String name, String type) throws Exception {
        MvcResult result = mockMvc.perform(post(clients)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("SERVER".equals(type)
                                ? Map.of("name", name, "type", type, "requireAuthentication", true,
                                        "services", ALL_SERVICES)
                                : Map.of("name", name, "type", type, "requireAuthentication", true))))
                .andExpect(status().isCreated()).andReturn();
        JsonNode node = objectMapper.readTree(result.getResponse().getContentAsString());
        return new Client(node.get("clientKey").asString(), node.get("token").asString());
    }

    private ResultActions platformMethod(Fixture f, String method, boolean enabled, boolean allowByok)
            throws Exception {
        return mockMvc.perform(withBoss(put("/" + f.slug() + "/services/nexxpay/methods/" + method), f)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("enabled", enabled, "allowByok", allowByok))));
    }

    private ResultActions credentials(Fixture f, String method, Map<String, String> values) throws Exception {
        return mockMvc.perform(withBoss(put(f.orgPath() + "/nexxpay/methods/" + method + "/credentials"), f)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("credentials", values))));
    }

    private ResultActions tenantMethod(Fixture f, String method, boolean enabled, String mode) throws Exception {
        return mockMvc.perform(withBoss(put(f.orgPath() + "/nexxpay/methods/" + method), f)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("enabled", enabled, "mode", mode))));
    }

    /** As the tenant's backend: the client-scoped path, without the organisation id; a fresh key unless given. */
    private ResultActions pay(Fixture f, Client client, Map<String, ?> body, String idempotencyKey)
            throws Exception {
        MockHttpServletRequestBuilder request = post("/" + f.slug() + "/organisations/payments")
                .header("X-Client-Id", client.clientKey())
                .header("Authorization", bearer(client.token()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(body))
                .header("Idempotency-Key", idempotencyKey != null ? idempotencyKey : UUID.randomUUID().toString());
        return mockMvc.perform(request);
    }

    private long idOf(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    private ResultActions readPayment(Fixture f, long id) throws Exception {
        return mockMvc.perform(get("/" + f.slug() + "/organisations/payments/" + id)
                .header("X-Client-Id", f.server().clientKey())
                .header("Authorization", bearer(f.server().token())));
    }

    private static MockHttpServletRequestBuilder withBoss(MockHttpServletRequestBuilder request, Fixture f) {
        return request.header("Authorization", bearer(f.boss()));
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }
}

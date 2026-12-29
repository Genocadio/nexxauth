package com.nexxserve.nexxauth.service.maintenance;

import com.nexxserve.nexxauth.security.jwt.ResealBatch;
import com.nexxserve.nexxauth.service.organisation.OrgKeyService;
import com.nexxserve.nexxauth.service.payment.NexxpayProviderAccounts;
import com.nexxserve.nexxauth.service.payment.OrganisationPaymentMethodService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.function.BiFunction;

/**
 * At start-up, seals every secret at rest with the current encryption key:
 * organisation private signing keys (including legacy plaintext ones),
 * tenants' own payment credentials and NexxPay's own provider keys. This completes a key rotation (see
 * {@code SigningKeyCipher}); it is a no-op once everything is current.
 */
@Component
public class EncryptionKeyRotation implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(EncryptionKeyRotation.class);
    private static final int PAGE_SIZE = 200;

    private final OrgKeyService orgKeyService;
    private final OrganisationPaymentMethodService paymentMethods;
    private final NexxpayProviderAccounts providerAccounts;

    public EncryptionKeyRotation(OrgKeyService orgKeyService, OrganisationPaymentMethodService paymentMethods,
                                 NexxpayProviderAccounts providerAccounts) {
        this.providerAccounts = providerAccounts;
        this.orgKeyService = orgKeyService;
        this.paymentMethods = paymentMethods;
    }

    @Override
    public void run(ApplicationArguments args) {
        int keys = resealAll(orgKeyService::resealPrivateKeys);
        int credentials = resealAll(paymentMethods::resealCredentials)
                + resealAll(providerAccounts::resealKeys);
        if (keys + credentials > 0) {
            log.info("Sealed {} signing key(s) and {} set(s) of payment credentials with the current encryption key",
                    keys, credentials);
        }
    }

    /** Runs a reseal pass page by page (one transaction each), so memory stays flat. */
    public static int resealAll(BiFunction<Integer, Integer, ResealBatch> pass) {
        int total = 0;
        ResealBatch batch;
        int page = 0;
        do {
            batch = pass.apply(page++, PAGE_SIZE);
            total += batch.resealed();
        } while (batch.more());
        return total;
    }
}

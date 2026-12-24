package com.nexxserve.nexxauth.service.maintenance;

import com.nexxserve.nexxauth.service.organisation.OrgKeyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Encrypts organisation private signing keys stored before encryption at rest
 * existed. Idempotent: already-encrypted rows are skipped, so it is a no-op on
 * every start after the first.
 */
@Component
public class SigningKeyEncryptionBackfill implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SigningKeyEncryptionBackfill.class);

    private final OrgKeyService orgKeyService;

    public SigningKeyEncryptionBackfill(OrgKeyService orgKeyService) {
        this.orgKeyService = orgKeyService;
    }

    @Override
    public void run(ApplicationArguments args) {
        int n = orgKeyService.encryptLegacyPrivateKeys();
        if (n > 0) {
            log.info("Encrypted {} organisation signing key(s) at rest", n);
        }
    }
}

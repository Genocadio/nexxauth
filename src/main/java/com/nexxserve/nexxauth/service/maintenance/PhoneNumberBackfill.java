package com.nexxserve.nexxauth.service.maintenance;

import com.nexxserve.nexxauth.entity.OrganisationUserPhone;
import com.nexxserve.nexxauth.repository.OrganisationUserPhoneRepository;
import com.nexxserve.nexxauth.util.Phones;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Brings stored organisation user phone numbers to E.164 at startup, so rows
 * written before {@link Phones} formatted numbers match the lookups made now.
 *
 * <p>Only numbers with a country code ({@code +...}) are touched; numbers
 * stored without one are left as they are (there is no default country). A
 * number whose E.164 form already belongs to another row of the same
 * organisation is skipped and logged for an admin to resolve: merging accounts
 * automatically is not safe. Idempotent: once a row is E.164 it is unchanged.
 */
@Component
public class PhoneNumberBackfill implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PhoneNumberBackfill.class);

    private final OrganisationUserPhoneRepository phoneRepository;

    public PhoneNumberBackfill(OrganisationUserPhoneRepository phoneRepository) {
        this.phoneRepository = phoneRepository;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        int updated = 0;
        for (OrganisationUserPhone row : phoneRepository.findByPhoneStartingWith("+")) {
            String current = row.getPhone();
            String canonical = Phones.normalize(current);
            if (canonical == null || canonical.equals(current)) {
                continue;
            }
            Long orgId = row.getOrganisation().getId();
            if (phoneRepository.existsByOrganisationIdAndPhone(orgId, canonical)) {
                log.warn("Phone backfill: row {} in organisation {} ({}) duplicates an existing number as {}; left unchanged",
                        row.getId(), orgId, current, canonical);
                continue;
            }
            row.setPhone(canonical);
            phoneRepository.saveAndFlush(row);
            updated++;
        }
        if (updated > 0) {
            log.info("Phone backfill: {} stored number(s) converted to E.164", updated);
        }
    }
}

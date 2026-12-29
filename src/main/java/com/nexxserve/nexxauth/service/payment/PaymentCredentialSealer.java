package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.entity.NexxpayProviderAccount;
import com.nexxserve.nexxauth.entity.OrganisationPaymentMethod;
import com.nexxserve.nexxauth.security.jwt.SigningKeyCipher;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.security.GeneralSecurityException;
import java.util.Map;

/**
 * Seals a tenant's provider credentials with the deployment's at-rest key
 * (AES-GCM, the same key that protects signing keys). The organisation and
 * method are bound in as associated data, so a sealed value copied to another
 * row does not open.
 */
@Component
public class PaymentCredentialSealer {

    private static final TypeReference<Map<String, String>> MAP = new TypeReference<>() { };

    private final SigningKeyCipher cipher;
    private final ObjectMapper objectMapper;

    public PaymentCredentialSealer(SigningKeyCipher cipher, ObjectMapper objectMapper) {
        this.cipher = cipher;
        this.objectMapper = objectMapper;
    }

    public void seal(OrganisationPaymentMethod row, Map<String, String> credentials) {
        row.setCredentialsCiphertext(cipher.encrypt(objectMapper.writeValueAsString(credentials), boundTo(row)));
    }

    public ProviderCredentials open(OrganisationPaymentMethod row) {
        try {
            String json = cipher.decrypt(row.getCredentialsCiphertext(), boundTo(row));
            return new ProviderCredentials(row.getMode(), objectMapper.readValue(json, MAP));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Stored payment credentials do not open; set them again", e);
        }
    }

    /** Whether the row's credentials are sealed with the current encryption key. */
    public boolean isCurrent(OrganisationPaymentMethod row) {
        return cipher.isCurrent(row.getCredentialsCiphertext());
    }

    /** Seals the row's credentials again with the current encryption key. */
    public void reseal(OrganisationPaymentMethod row) throws GeneralSecurityException {
        row.setCredentialsCiphertext(cipher.reseal(row.getCredentialsCiphertext(), boundTo(row)));
    }

    /** The operator's keys for a method, bound to that method. */
    public void seal(NexxpayProviderAccount row, Map<String, String> credentials) {
        row.setCredentialsCiphertext(cipher.encrypt(objectMapper.writeValueAsString(credentials), boundTo(row)));
    }

    public Map<String, String> open(NexxpayProviderAccount row) {
        try {
            return objectMapper.readValue(cipher.decrypt(row.getCredentialsCiphertext(), boundTo(row)), MAP);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("NexxPay's stored " + row.getMethod()
                    + " provider keys do not open; set them again", e);
        }
    }

    public boolean isCurrent(NexxpayProviderAccount row) {
        return cipher.isCurrent(row.getCredentialsCiphertext());
    }

    public void reseal(NexxpayProviderAccount row) throws GeneralSecurityException {
        row.setCredentialsCiphertext(cipher.reseal(row.getCredentialsCiphertext(), boundTo(row)));
    }

    static String boundTo(NexxpayProviderAccount row) {
        return "nexxpay:operator:" + row.getMethod();
    }

    static String boundTo(OrganisationPaymentMethod row) {
        return "nexxpay:" + row.getOrganisation().getId() + ":" + row.getMethod();
    }
}

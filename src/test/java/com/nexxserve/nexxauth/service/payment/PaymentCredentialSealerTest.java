package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationPaymentMethod;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.entity.PaymentMode;
import com.nexxserve.nexxauth.security.jwt.SigningKeyCipher;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentCredentialSealerTest {

    private final PaymentCredentialSealer sealer = new PaymentCredentialSealer(
            new SigningKeyCipher(Base64.getEncoder().encodeToString(new byte[32]), null),
            JsonMapper.builder().build());

    @Test
    void opensWhatItSealedForTheSameTenantAndMethod() {
        OrganisationPaymentMethod row = row(7L, PaymentMethod.MOMO);
        sealer.seal(row, Map.of("apiKey", "k-123"));

        assertThat(row.getCredentialsCiphertext()).doesNotContain("k-123");
        ProviderCredentials opened = sealer.open(row);
        assertThat(opened.values()).containsEntry("apiKey", "k-123");
        assertThat(opened.mode()).isEqualTo(PaymentMode.BYOK);
        assertThat(opened.toString()).doesNotContain("k-123");
    }

    @Test
    void sealedValueCopiedToAnotherTenantOrMethodDoesNotOpen() {
        OrganisationPaymentMethod row = row(7L, PaymentMethod.MOMO);
        sealer.seal(row, Map.of("apiKey", "k-123"));

        OrganisationPaymentMethod otherTenant = row(8L, PaymentMethod.MOMO);
        otherTenant.setCredentialsCiphertext(row.getCredentialsCiphertext());
        OrganisationPaymentMethod otherMethod = row(7L, PaymentMethod.AIRTEL_MONEY);
        otherMethod.setCredentialsCiphertext(row.getCredentialsCiphertext());

        assertThatThrownBy(() -> sealer.open(otherTenant)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> sealer.open(otherMethod)).isInstanceOf(IllegalStateException.class);
    }

    private static OrganisationPaymentMethod row(long organisationId, PaymentMethod method) {
        Organisation organisation = new Organisation();
        organisation.setId(organisationId);
        OrganisationPaymentMethod row = new OrganisationPaymentMethod(organisation, method);
        row.setMode(PaymentMode.BYOK);
        return row;
    }
}

package com.nexxserve.nexxauth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The API's OpenAPI description is served without signing in and covers the tenant APIs. */
@SpringBootTest
@AutoConfigureMockMvc
class OpenApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void theSpecIsServedAndDescribesTheTenantApis() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").exists())
                .andExpect(jsonPath("$.components.securitySchemes.bearer.scheme").value("bearer"))
                .andExpect(jsonPath("$.paths['/{platformSlug}/organisations/{organisationId}/payments']").exists())
                .andExpect(jsonPath("$.paths['/{platformSlug}/organisations/{organisationId}/webhooks/deliveries']")
                        .exists());
    }

    @Test
    void tenantOperationsSayWhoMayCallAndHowTheyFail() throws Exception {
        String payments = "$.paths['/{platformSlug}/organisations/{organisationId}/payments'].post";
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(payments + ".tags[0]").value("Payments"))
                .andExpect(jsonPath(payments + ".description").value(containsString("Who may call")))
                .andExpect(jsonPath(payments + ".responses['409'].content['application/json'].schema['$ref']")
                        .value("#/components/schemas/ErrorResponse"))
                .andExpect(jsonPath(payments + ".responses['429']").exists())
                .andExpect(jsonPath(payments + ".responses['401']").exists())
                .andExpect(jsonPath("$.components.schemas.ErrorResponse.properties.fieldErrors").exists())
                .andExpect(jsonPath("$.components.schemas.CreatePaymentRequest.properties.amount.example")
                        .value(1500))
                .andExpect(jsonPath("$.paths['/{slug}/organisations/{organisationId}/clients/{clientKey}/effective']"
                        + ".get.summary").exists())
                .andExpect(jsonPath("$.tags[?(@.name == 'Webhooks')].description").exists());
    }

    @Test
    void responseFieldsAreAlwaysPresentAndOnlyNullableOnesMayBeNull() throws Exception {
        String payment = "$.components.schemas.PaymentResponse";
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(payment + ".required", hasItems("needsReview", "status", "failureCode")))
                .andExpect(jsonPath(payment + ".properties.failureReason.type", hasItems("string", "null")))
                .andExpect(jsonPath(payment + ".properties.failureCode.enum", hasItem(nullValue())))
                .andExpect(jsonPath(payment + ".properties.currency.type").value("string"))
                // Request bodies keep their own optional fields.
                .andExpect(jsonPath("$.components.schemas.UpdateOrganisationClientRequest.required").doesNotExist())
                // Records that omit nulls are left as they are.
                .andExpect(jsonPath("$.components.schemas.OrgAuthResponse.required").doesNotExist());
    }
}

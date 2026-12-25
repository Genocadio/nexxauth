package com.nexxserve.nexxauth.dto.response;

import java.util.List;

/** NexxPay for one tenant: whether payments are simulated, and its methods. */
public record OrganisationPaymentsConfigResponse(boolean enabled, boolean sandbox, List<String> currencies,
                                                 List<OrganisationPaymentMethodResponse> methods) {
}

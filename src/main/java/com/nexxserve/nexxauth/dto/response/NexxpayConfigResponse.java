package com.nexxserve.nexxauth.dto.response;

import java.util.List;

/** NexxPay for one platform: the operator's settings and the platform's methods. */
public record NexxpayConfigResponse(boolean enabled, boolean sandbox, List<String> currencies,
                                    List<PlatformPaymentMethodResponse> methods) {
}

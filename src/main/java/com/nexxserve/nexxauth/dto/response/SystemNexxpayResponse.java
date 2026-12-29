package com.nexxserve.nexxauth.dto.response;

import java.util.List;

/**
 * NexxPay for the system owner. {@code enabled}, {@code sandbox} and
 * {@code currencies} are deployment settings ({@code NEXXPAY_*}); the methods
 * are set here.
 */
public record SystemNexxpayResponse(boolean enabled, boolean sandbox, List<String> currencies,
                                    List<SystemPaymentMethodResponse> methods) {
}

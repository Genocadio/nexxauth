package com.nexxserve.nexxauth.dto.response;

/**
 * Payments in one group (a day, a month, a platform, ...) and one currency.
 * Money columns count succeeded payments only, in the smallest unit.
 *
 * @param key              what the group is: a date ("2026-12-29"), a month ("2026-12"), an id or a name
 * @param label            how to show it
 * @param amountMinor      paid, whichever account it landed in
 * @param collectedMinor   of which landed in NexxPay's account
 * @param feeMinor         NexxPay's fees on it
 * @param providerFeeMinor what the providers charge NexxPay on it
 * @param marginMinor      NexxPay's share: fees less the providers'
 * @param owedMinor        what NexxPay owes the organisations: collected less fees
 */
public record SystemPaymentTotals(String key, String label, String currency, long payments, long succeeded,
                                  long failed, long pending, long expired, long amountMinor, long collectedMinor,
                                  long feeMinor, long providerFeeMinor, long marginMinor, long owedMinor) {
}

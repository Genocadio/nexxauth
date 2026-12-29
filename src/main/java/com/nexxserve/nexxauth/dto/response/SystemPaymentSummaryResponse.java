package com.nexxserve.nexxauth.dto.response;

import java.time.LocalDate;
import java.util.List;

/**
 * Payments in a period, grouped.
 *
 * @param groupBy DAY, MONTH, PLATFORM, ORGANISATION, METHOD, PROVIDER or SINK
 * @param zone    the time zone days and months are counted in
 * @param from    first day, inclusive
 * @param to      last day, inclusive
 * @param totals  the whole period, one row per currency
 * @param rows    one row per group and currency, in order
 */
public record SystemPaymentSummaryResponse(String groupBy, String zone, LocalDate from, LocalDate to,
                                           List<SystemPaymentTotals> totals, List<SystemPaymentTotals> rows) {
}

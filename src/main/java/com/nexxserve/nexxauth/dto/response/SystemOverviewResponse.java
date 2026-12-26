package com.nexxserve.nexxauth.dto.response;

import java.util.Map;

/**
 * Installation-wide totals for the system owner.
 *
 * @param notificationsLast24h sends in the last 24 hours by status (SENT, DELIVERED, FAILED)
 * @param paymentsLast24h      payments in the last 24 hours by status
 */
public record SystemOverviewResponse(long platforms, long organisations, long platformUsers,
                                     long organisationUsers, long clients,
                                     Map<String, Long> notificationsLast24h,
                                     Map<String, Long> paymentsLast24h,
                                     boolean nexxnotifyConfigured) {
}

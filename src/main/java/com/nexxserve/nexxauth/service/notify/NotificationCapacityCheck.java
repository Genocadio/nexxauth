package com.nexxserve.nexxauth.service.notify;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Refuses to start when sends could take most of the database pool. A send
 * runs inside the transaction that stores its code (so a failed send rolls the
 * code back), and that transaction holds a connection while nexxnotify answers:
 * {@code NEXXNOTIFY_MAX_CONCURRENT_SENDS} of them at once must leave at least
 * half of {@code DB_POOL_SIZE} for everything else.
 */
@Component
public class NotificationCapacityCheck {

    public NotificationCapacityCheck(NexxnotifyProperties properties,
                                     @Value("${spring.datasource.hikari.maximum-pool-size:10}") int poolSize) {
        check(properties.getMaxConcurrentSends(), poolSize);
    }

    static void check(int maxConcurrentSends, int poolSize) {
        if (maxConcurrentSends < 1) {
            throw new IllegalStateException("NEXXNOTIFY_MAX_CONCURRENT_SENDS must be at least 1");
        }
        if (maxConcurrentSends * 2 > poolSize) {
            throw new IllegalStateException("NEXXNOTIFY_MAX_CONCURRENT_SENDS (" + maxConcurrentSends
                    + ") must be at most half of DB_POOL_SIZE (" + poolSize + "): each send holds a database "
                    + "connection while nexxnotify answers. Lower it or raise DB_POOL_SIZE.");
        }
    }
}

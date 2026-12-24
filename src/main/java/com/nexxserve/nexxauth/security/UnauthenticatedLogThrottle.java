package com.nexxserve.nexxauth.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.nexxserve.nexxauth.util.ClientIps;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Bounds the database rows written for events anyone can trigger without
 * credentials (an invalid or expired token, an unknown client id, a rejected
 * CORS origin). Each such event used to persist a log row, so a flood of
 * garbage requests became a flood of inserts. Now at most
 * {@value #PER_SOURCE_PER_MINUTE} rows per event and client IP per minute, and
 * {@value #GLOBAL_PER_MINUTE} per minute in all, are persisted; the rest go
 * only to the application log (one summary line per minute), which is cheap.
 * Events of authenticated or credential-checking flows (failed logins,
 * lockouts, token reuse) are not throttled.
 */
@Component
public class UnauthenticatedLogThrottle {

    private static final Logger log = LoggerFactory.getLogger(UnauthenticatedLogThrottle.class);
    static final int PER_SOURCE_PER_MINUTE = 5;
    static final int GLOBAL_PER_MINUTE = 200;

    private final Cache<String, AtomicInteger> perSource = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(1))
            .maximumSize(50_000)
            .build();
    private final AtomicLong windowStart = new AtomicLong(System.currentTimeMillis());
    private final AtomicInteger globalCount = new AtomicInteger();
    private final AtomicInteger suppressed = new AtomicInteger();

    /** True when this occurrence of {@code event} may be persisted. */
    public boolean allow(String event) {
        rollWindow();
        String key = event + "|" + currentIp();
        int forSource = perSource.get(key, k -> new AtomicInteger()).incrementAndGet();
        if (forSource > PER_SOURCE_PER_MINUTE || globalCount.incrementAndGet() > GLOBAL_PER_MINUTE) {
            suppressed.incrementAndGet();
            return false;
        }
        return true;
    }

    private void rollWindow() {
        long now = System.currentTimeMillis();
        long start = windowStart.get();
        if (now - start >= 60_000 && windowStart.compareAndSet(start, now)) {
            globalCount.set(0);
            int dropped = suppressed.getAndSet(0);
            if (dropped > 0) {
                log.warn("AUDIT event=UNAUTHENTICATED_EVENTS_THROTTLED detail=\"{} unauthenticated security "
                        + "event(s) not persisted in the last minute\"", dropped);
            }
        }
    }

    private static String currentIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return ClientIps.resolve(attrs.getRequest());
        }
        return "-";
    }
}

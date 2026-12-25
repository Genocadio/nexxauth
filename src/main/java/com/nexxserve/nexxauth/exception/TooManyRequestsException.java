package com.nexxserve.nexxauth.exception;

import org.springframework.http.HttpStatus;

/**
 * A per-account or per-tenant budget is spent; the caller should retry later.
 * The response carries {@code Retry-After} when the wait is known.
 */
public class TooManyRequestsException extends ApiException {

    private final Long retryAfterSeconds;

    public TooManyRequestsException(String message) {
        this(message, null);
    }

    public TooManyRequestsException(String message, Long retryAfterSeconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, message);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public Long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}

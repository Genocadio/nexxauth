package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.entity.NotificationFailureCode;

/** A send that did not go out, with why in NexxAuth's terms. */
public class NotificationSendException extends IllegalStateException {

    private final transient NotificationFailureCode code;

    public NotificationSendException(NotificationFailureCode code, String message) {
        super(message);
        this.code = code;
    }

    public NotificationSendException(NotificationFailureCode code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public NotificationFailureCode code() {
        return code;
    }
}

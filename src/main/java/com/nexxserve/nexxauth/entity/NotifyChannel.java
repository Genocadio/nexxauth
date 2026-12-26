package com.nexxserve.nexxauth.entity;

import java.util.Locale;

/** The channels NexxNotify can send on, named as NexxNotify names them in lower case. */
public enum NotifyChannel {
    EMAIL,
    SMS,
    WHATSAPP,
    PUSH;

    /** The channel's name on the NexxNotify API ({@code email}, {@code sms}, ...). */
    public String apiName() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The channel a verification is sent on. */
    public static NotifyChannel of(VerificationChannel channel) {
        return channel == VerificationChannel.SMS ? SMS : EMAIL;
    }
}

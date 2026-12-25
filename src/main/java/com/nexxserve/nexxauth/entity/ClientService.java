package com.nexxserve.nexxauth.entity;

import java.util.EnumSet;
import java.util.Set;

/**
 * An organisation API a client may call with its own token, beyond the
 * end-user auth endpoints (login, register, ...) that every client reaches
 * (shaped by {@code allowLogin}, {@code allowRegister}, ...).
 *
 * <p>Only {@link ClientType#SERVER} clients can hold any: their token lives on
 * the tenant's server. A web page or a mobile app ships everything it has to
 * every user, so a token in it is public; an app that needs a payment or a user
 * change asks its own backend, which calls with a SERVER client.
 */
public enum ClientService {
    /** Manage the organisation's users: list, create, update, delete, read the user-field schema. */
    USERS,
    /** Create payments, read them and their history, close reviews. Moves money: opt-in. */
    PAYMENTS,
    /** Read the delivery records of codes and links sent to users. */
    NOTIFICATIONS,
    /** Read webhook deliveries, redeliver them, send test events. */
    WEBHOOKS;

    /** What a client of {@code type} may ever hold. */
    public static Set<ClientService> allowedFor(ClientType type) {
        return type == ClientType.SERVER ? EnumSet.allOf(ClientService.class) : EnumSet.noneOf(ClientService.class);
    }

    /** The part of {@code stored} a client of {@code type} may really use. */
    public static Set<ClientService> effective(ClientType type, Set<ClientService> stored) {
        Set<ClientService> effective = allowedFor(type);
        if (stored == null) {
            effective.clear();
        } else {
            effective.retainAll(stored);
        }
        return effective;
    }

    /** What a new client of {@code type} gets when none are asked for: everything but payments. */
    public static Set<ClientService> defaultsFor(ClientType type) {
        Set<ClientService> defaults = allowedFor(type);
        defaults.remove(PAYMENTS);
        return defaults;
    }
}

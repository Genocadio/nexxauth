package com.nexxserve.nexxauth.entity;

import com.nexxserve.nexxauth.security.client.ClientTokenFilter;

/**
 * The kind of app a client is. The type drives the access rules enforced by
 * {@link ClientTokenFilter}:
 * <ul>
 *   <li>{@code WEB} — never authenticated; only the organisation auth endpoints
 *       (login, register, refresh, logout), unless the request carries a valid
 *       org-user JWT (then the user proceeds under their own roles); CORS
 *       origins apply.</li>
 *   <li>{@code SERVER} — always authenticated with a static client token; may
 *       use the {@link ClientService}s it was given (users, payments,
 *       notifications, webhooks) for its own organisation.</li>
 *   <li>{@code ANDROID}/{@code IOS} — {@code requireAuthentication} is
 *       configurable, but a token shipped in an app is public, so it never
 *       grants a service: like web clients they reach the organisation auth
 *       endpoints, and a valid org-user JWT proceeds under the user's own
 *       roles.</li>
 * </ul>
 * When no {@code X-Client-Id} is present at all, organisation access is default-deny
 * for an org user from a foreign origin — a client must be configured for external
 * browser access; the same-origin/server path (admin console, server-side portal)
 * is exempt.
 */
public enum ClientType {
    WEB,
    ANDROID,
    IOS,
    SERVER
}

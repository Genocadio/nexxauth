package com.nexxserve.nexxauth.entity;

/**
 * A way to prove who you are when signing in to an organisation. What
 * {@code /auth/identify} lists, and what {@code /auth/login} is asked to use.
 * A new way (a passkey) is a new value here and a new rule in
 * {@code SignInMethods}.
 */
public enum SignInMethod {
    /** The account's password. */
    PASSWORD("PASSWORD"),
    /** A one-time code sent to the email or phone typed. */
    CODE("OTP");

    private final String restrictionName;

    SignInMethod(String restrictionName) {
        this.restrictionName = restrictionName;
    }

    /** The name a client's or role's allowed-methods list uses for it. */
    public String restrictionName() {
        return restrictionName;
    }
}

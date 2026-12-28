package com.nexxserve.nexxauth.entity;

/** What a code sent to a console account is for. */
public enum PlatformUserCodePurpose {
    /** Proving the account's email, before its first tokens. */
    EMAIL_VERIFICATION,
    /** Choosing a new password for a forgotten one. */
    PASSWORD_RESET
}

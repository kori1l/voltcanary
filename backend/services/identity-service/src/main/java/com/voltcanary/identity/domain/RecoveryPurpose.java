package com.voltcanary.identity.domain;

/** Why an account email carries a code. */
public enum RecoveryPurpose {
    PASSWORD_RESET,
    EMAIL_VERIFICATION,
}

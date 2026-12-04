package com.voltcanary.identity.domain;

/** The same password bounds apply to registration, change and recovery. */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 128;

    private PasswordPolicy() {}
}

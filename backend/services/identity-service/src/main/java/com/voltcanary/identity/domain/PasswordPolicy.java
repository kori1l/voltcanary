package com.voltcanary.identity.domain;

/** The same password bounds apply to registration, change and recovery. */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 128;

    /** Names a line of the identity messages; validation reads it in the language of the request. */
    public static final String MIXED_CHARACTERS_MESSAGE = "{PASSWORD_REQUIRES_MIXED_CHARACTERS}";

    private PasswordPolicy() {}
}

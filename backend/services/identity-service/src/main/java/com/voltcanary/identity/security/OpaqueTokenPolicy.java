package com.voltcanary.identity.security;

/** Opaque refresh and recovery credentials use 256 bits of random entropy. */
public final class OpaqueTokenPolicy {

    public static final int RANDOM_BYTES = 32;

    private OpaqueTokenPolicy() {}
}

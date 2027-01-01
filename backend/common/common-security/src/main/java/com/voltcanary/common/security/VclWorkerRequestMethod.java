package com.voltcanary.common.security;

/** Only the methods admitted by the signed worker request profile. */
public enum VclWorkerRequestMethod {
    GET,
    POST;

    public static VclWorkerRequestMethod fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Worker request method is required");
        }
        return valueOf(value);
    }
}

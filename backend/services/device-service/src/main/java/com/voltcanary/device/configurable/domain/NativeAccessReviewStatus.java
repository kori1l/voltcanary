package com.voltcanary.device.configurable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.voltcanary.vcl.VclException;

public enum NativeAccessReviewStatus {
    PREPARED,
    SUCCEEDED,
    CANCELLED;

    @JsonCreator
    public static NativeAccessReviewStatus fromWire(String value) {
        try {
            return valueOf(value);
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw new VclException("NATIVE_GRANT_INTEGRITY", "");
        }
    }
}

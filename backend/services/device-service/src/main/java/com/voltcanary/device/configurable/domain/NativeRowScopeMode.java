package com.voltcanary.device.configurable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.voltcanary.vcl.VclException;

public enum NativeRowScopeMode {
    ALL,
    IDS;

    @JsonCreator
    public static NativeRowScopeMode fromWire(String value) {
        try {
            return valueOf(value);
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw new VclException("NATIVE_SCOPE_INVALID", "");
        }
    }
}

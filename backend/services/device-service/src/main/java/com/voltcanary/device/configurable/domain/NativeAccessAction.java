package com.voltcanary.device.configurable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclMutationOperation;

public enum NativeAccessAction {
    READ,
    HISTORY,
    INSERT,
    UPDATE,
    DELETE;

    @JsonCreator
    public static NativeAccessAction fromWire(String value) {
        try {
            return valueOf(value);
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw new VclException("NATIVE_SCOPE_INVALID", "");
        }
    }

    public static NativeAccessAction forMutation(VclMutationOperation operation) {
        return switch (operation) {
            case INSERT -> INSERT;
            case UPDATE -> UPDATE;
            case DELETE -> DELETE;
        };
    }

    public boolean mutating() {
        return switch (this) {
            case INSERT, UPDATE, DELETE -> true;
            case READ, HISTORY -> false;
        };
    }
}

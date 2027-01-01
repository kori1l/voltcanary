package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Grammar-owned row operations, independent of access actions and import modes. */
public enum VclMutationOperation {
    INSERT,
    UPDATE,
    DELETE;

    @JsonCreator
    public static VclMutationOperation fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Mutation operation is required");
        }
        return valueOf(value);
    }
}

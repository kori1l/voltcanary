package com.voltcanary.vcl;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Arrays;
import java.util.Optional;

/** Emission policies admitted by evaluated window operators. */
public enum VclWindowEmission {
    ON_CLOSE,
    LOWER_BOUND_PROVEN;

    public boolean matches(JsonNode value) {
        return value != null && value.isTextual() && name().equals(value.textValue());
    }

    public static Optional<VclWindowEmission> recognized(JsonNode value) {
        if (value == null || !value.isTextual()) {
            return Optional.empty();
        }
        return Arrays.stream(values())
            .filter(mode -> mode.matches(value))
            .findFirst();
    }
}

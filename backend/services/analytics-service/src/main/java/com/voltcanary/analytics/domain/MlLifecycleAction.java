package com.voltcanary.analytics.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;
import java.util.Objects;

/** Operations supported by the reviewed lifecycle impact endpoints. */
public enum MlLifecycleAction {
    ARCHIVE,
    DELETE;

    public static final String DEFAULT_QUERY_VALUE = "delete";

    @JsonCreator
    public static MlLifecycleAction parse(String value) {
        return value == null || value.isBlank()
            ? DELETE
            : valueOf(value.trim().toUpperCase(Locale.ROOT));
    }

    public static MlLifecycleAction orDefault(MlLifecycleAction value) {
        return Objects.requireNonNullElse(value, DELETE);
    }

    @JsonValue
    public String wireValue() {
        return name().toLowerCase(Locale.ROOT);
    }
}

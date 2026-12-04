package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;

/** View-level permissions, including owner-only lifecycle actions outside sharing grants. */
public enum DashboardPermission {
    VIEW("view"),
    EDIT("edit"),
    PUBLISH("publish"),
    MANAGE_SHARING("manage_sharing"),
    ARCHIVE("archive"),
    COPY("copy"),
    HISTORY("history"),
    EXPORT("export"),
    DELETE("delete"),
    RESTORE("restore");

    private final String wireValue;

    DashboardPermission(String wireValue) {
        this.wireValue = wireValue;
    }

    @JsonValue
    public String wireValue() {
        return wireValue;
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static DashboardPermission fromWire(String value) {
        return Arrays.stream(values())
            .filter(permission -> permission.wireValue.equals(value))
            .findFirst()
            .orElseThrow(() ->
                new IllegalArgumentException("Unsupported dashboard permission: " + value)
            );
    }
}

package com.voltcanary.aiagent.domain.outcome;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** Editable dashboard root fields with their exact definition path. */
public enum DashboardField {
    NAME("name", List.of("name")),
    PERIOD("period", List.of("defaultContext", "time", "preset")),
    /** The authorized scope may grow for a new widget; it never drops a device. */
    DEVICES("deviceRefs", List.of("defaultContext", "scope", "deviceIds"));

    private final String wire;
    private final List<String> path;

    DashboardField(String wire, List<String> path) {
        this.wire = wire;
        this.path = path;
    }

    /** Field token used by compiler masks. */
    public String wireValue() {
        return wire;
    }

    public List<String> path() {
        return path;
    }

    public static Optional<DashboardField> recognized(String value) {
        return Arrays.stream(values())
            .filter(field -> field.wire.equals(value))
            .findFirst();
    }
}

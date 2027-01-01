package com.voltcanary.aiagent.domain.outcome;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Editable widget fields. Each one owns the exact definition paths it may touch; the first path holds
 * its value. Geometry fields only affect layouts and own no definition path.
 */
public enum WidgetField {
    TITLE("title", List.of("title")),
    PERIOD("period", List.of("query", "time", "preset")),
    VISUALIZATION("visualization", List.of("presentation", "visualization")),
    DEVICES(
        "deviceRefs",
        List.of("binding", "deviceIds"),
        List.of("query", "series"),
        List.of("query", "sourceId"),
        List.of("query", "vehicleSources")
    ),
    SOURCE("sourceRef", List.of("query", "sourceId"), List.of("query", "vehicleSources")),
    VEHICLE_FIELD("vehicleField", List.of("presentation", "vehicleField")),
    METRIC("metric", List.of("query", "metric"), List.of("query", "series")),
    UNIT("unit", List.of("query", "unit")),
    REDUCER("reducer", List.of("query", "reducer")),
    TEXT("text", List.of("payload", "text")),
    WIDTH("width"),
    HEIGHT("height"),
    ORDER("order");

    private final String wire;
    private final List<List<String>> paths;

    @SafeVarargs
    WidgetField(String wire, List<String>... paths) {
        this.wire = wire;
        this.paths = List.of(paths);
    }

    /** Field token used by compiler masks. */
    public String wireValue() {
        return wire;
    }

    public List<List<String>> paths() {
        return paths;
    }

    public boolean isGeometry() {
        return paths.isEmpty();
    }

    public List<String> valuePath() {
        if (isGeometry()) {
            throw new IllegalStateException("Geometry has no definition value");
        }
        return paths.getFirst();
    }

    public static Optional<WidgetField> recognized(String value) {
        return Arrays.stream(values())
            .filter(field -> field.wire.equals(value))
            .findFirst();
    }
}

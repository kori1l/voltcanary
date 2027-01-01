package com.voltcanary.common.events.telemetry;

import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.BOOLEAN_UNIT;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.DIMENSIONLESS_UNIT;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.FIELD_KEY;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.FIELD_PATH;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.MAX_FIELDS;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.MAX_LABEL_LENGTH;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.MAX_UNIT_LENGTH;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

/** Declarative paths are relative to canonical metrics, never executable expressions. */
public record TelemetryFieldPolicy(List<Field> fields) {
    public static final String CONFIGURATION_KEY = "telemetryPolicy";
    private static final String TRANSPORT_KEY = "transport";
    private static final String TRANSPORT_PATH_PREFIX = TRANSPORT_KEY + ".";
    private static final int TRANSPORT_PATH_SEGMENTS = 2;
    private static final String VARIABLE_KEY_PREFIX = "var_";
    private static final String PROCESSING_CONTEXT_KEY = "processingContext";
    private static final Set<TelemetryFieldType> DIMENSIONLESS_TYPES = Set.of(
        TelemetryFieldType.POINT,
        TelemetryFieldType.SPATIAL_REF,
        TelemetryFieldType.INSTANT
    );
    private static final Set<String> CANONICAL = Set.of(
        GpsMetrics.LATITUDE_KEY,
        GpsMetrics.LONGITUDE_KEY,
        "speedKmh",
        "headingDeg",
        "ignition",
        "fuelPercent",
        "odometerKm",
        "activePowerW",
        "voltageV",
        "currentA",
        "energyWh",
        "rssi",
        "temperatureC",
        "vibrationMmS",
        "runtimeHours",
        "powerFactor",
        "frequencyHz"
    );

    public record Field(
        String path,
        String key,
        String label,
        TelemetryFieldType type,
        String unit,
        boolean store,
        boolean display
    ) {}

    public TelemetryFieldPolicy {
        if (fields == null || fields.size() > MAX_FIELDS) {
            throw new IllegalArgumentException("Use at most " + MAX_FIELDS + " fields");
        }
        fields = List.copyOf(fields);
        Set<String> keys = new HashSet<>();
        Set<String> paths = new HashSet<>();
        for (Field field : fields) {
            if (
                field == null ||
                field.key() == null ||
                !FIELD_KEY.matcher(field.key()).matches() ||
                !keys.add(field.key()) ||
                !paths.add(field.path()) ||
                field.path() == null ||
                !FIELD_PATH.matcher(field.path()).matches() ||
                !ConfiguredFields.text(field.label(), MAX_LABEL_LENGTH) ||
                field.label().isBlank() ||
                !ConfiguredFields.text(field.unit(), MAX_UNIT_LENGTH) ||
                field.type() == null ||
                field.key().equals(ConfiguredFields.KEY) ||
                field.key().equals(TRANSPORT_KEY) ||
                field.key().startsWith(VARIABLE_KEY_PREFIX) ||
                field.key().equals(PROCESSING_CONTEXT_KEY)
            ) {
                throw new IllegalArgumentException("Invalid field path, key, label or type");
            }
            if (
                (field.type() == TelemetryFieldType.NUMBER ||
                    field.type() == TelemetryFieldType.DECIMAL) &&
                field.unit().equals(BOOLEAN_UNIT)
            ) {
                throw new IllegalArgumentException("Boolean is a reserved state-series unit");
            }
            if (
                DIMENSIONLESS_TYPES.contains(field.type()) &&
                !DIMENSIONLESS_UNIT.equals(field.unit())
            ) {
                throw new IllegalArgumentException(
                    "Spatial and instant fields require the dimensionless unit marker"
                );
            }
            if (
                CANONICAL.contains(field.key()) &&
                (!field.path().equals(field.key()) || field.type() != TelemetryFieldType.NUMBER)
            ) {
                throw new IllegalArgumentException(
                    "Canonical metric keys require their canonical path and numeric type"
                );
            }
        }
        boolean latitude = fields
            .stream()
            .anyMatch(field -> field.store() && field.key().equals(GpsMetrics.LATITUDE_KEY));
        boolean longitude = fields
            .stream()
            .anyMatch(field -> field.store() && field.key().equals(GpsMetrics.LONGITUDE_KEY));
        if (latitude != longitude) {
            throw new IllegalArgumentException("Store latitude and longitude together");
        }
    }

    public Map<String, Object> select(Map<String, Object> input) {
        return select(input, (field, value) -> value);
    }

    public Map<String, Object> select(
        Map<String, Object> input,
        BiFunction<Field, Object, Object> convert
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Object> configured = new LinkedHashMap<>();
        Map<String, Object> transport = new LinkedHashMap<>();
        for (Field field : fields) {
            if (!field.store()) {
                continue;
            }
            Object value = input;
            for (String segment : field.path().split("\\.")) {
                value = value instanceof Map<?, ?> map ? map.get(segment) : null;
            }
            if (value == null) {
                continue;
            }
            value = convert.apply(field, value);
            value = switch (field.type()) {
                case DECIMAL -> ConfiguredFields.canonicalDecimal(value);
                case POINT -> ConfiguredFields.canonicalPoint(value);
                case SPATIAL_REF -> ConfiguredFields.canonicalSpatialRef(value);
                case INSTANT -> ConfiguredFields.canonicalInstant(value);
                case NUMBER, BOOLEAN, STRING -> value;
            };
            Map<String, Object> descriptor = Map.of(
                ConfiguredFields.VALUE,
                value,
                ConfiguredFields.TYPE,
                field.type().wireValue(),
                ConfiguredFields.LABEL,
                field.label(),
                ConfiguredFields.UNIT,
                field.unit(),
                ConfiguredFields.DISPLAY,
                field.display()
            );
            if (
                !ConfiguredFields.valid(
                    Map.of(ConfiguredFields.KEY, Map.of(field.key(), descriptor))
                )
            ) {
                throw new IllegalArgumentException("Invalid value for " + field.key());
            }
            configured.put(field.key(), descriptor);
            if (CANONICAL.contains(field.key())) {
                result.put(field.key(), value);
            }
            if (
                field.path().startsWith(TRANSPORT_PATH_PREFIX) &&
                field.path().split("\\.").length == TRANSPORT_PATH_SEGMENTS &&
                !DIMENSIONLESS_TYPES.contains(field.type())
            ) {
                transport.put(field.path().substring(TRANSPORT_PATH_PREFIX.length()), value);
            }
        }
        if (
            result.containsKey(GpsMetrics.LATITUDE_KEY) &&
            result.containsKey(GpsMetrics.LONGITUDE_KEY) &&
            !transport.isEmpty()
        ) {
            result.put(TRANSPORT_KEY, transport);
        }
        if (!configured.isEmpty()) {
            result.put(ConfiguredFields.KEY, configured);
        }
        return result;
    }
}

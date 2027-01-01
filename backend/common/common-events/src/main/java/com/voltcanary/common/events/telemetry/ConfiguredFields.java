package com.voltcanary.common.events.telemetry;

import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.BOOLEAN_UNIT;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.DIMENSIONLESS_UNIT;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.EXACT_DECIMAL;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.FIELD_KEY;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.MAX_DECIMAL_PRECISION;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.MAX_DECIMAL_TEXT_LENGTH;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.MAX_FIELDS;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.MAX_INSTANT_TEXT_LENGTH;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.MAX_INSTANT_YEAR;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.MAX_LABEL_LENGTH;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.MAX_LATITUDE_DEGREES;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.MAX_LONGITUDE_DEGREES;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.MAX_NUMBER_MAGNITUDE;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.MAX_TEXT_LENGTH;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.MAX_UNIT_LENGTH;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.MIN_INSTANT_YEAR;
import static com.voltcanary.common.events.telemetry.TelemetryFieldConstraints.NANOSECONDS_PER_MICROSECOND;

import com.voltcanary.common.events.CanonicalUuid;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Bounded typed values selected by an authenticated source policy. */
public final class ConfiguredFields {

    public static final String KEY = "configuredFields";
    public static final String VALUE = "value";
    public static final String TYPE = "type";
    public static final String LABEL = "label";
    public static final String UNIT = "unit";
    public static final String DISPLAY = "display";
    private static final Set<String> DESCRIPTOR_KEYS = Set.of(VALUE, TYPE, LABEL, UNIT, DISPLAY);

    private ConfiguredFields() {}

    public static boolean valid(Map<String, Object> metrics) {
        if (metrics == null || !metrics.containsKey(KEY)) {
            return true;
        }
        if (!(metrics.get(KEY) instanceof Map<?, ?> fields) || fields.size() > MAX_FIELDS) {
            return false;
        }
        for (var entry : fields.entrySet()) {
            if (!(entry.getKey() instanceof String key) || !FIELD_KEY.matcher(key).matches()) {
                return false;
            }
            if (
                !(entry.getValue() instanceof Map<?, ?> field) ||
                !field.keySet().equals(DESCRIPTOR_KEYS)
            ) {
                return false;
            }
            if (
                !text(field.get(LABEL), MAX_LABEL_LENGTH) ||
                !text(field.get(UNIT), MAX_UNIT_LENGTH) ||
                !(field.get(DISPLAY) instanceof Boolean)
            ) {
                return false;
            }
            if (!(field.get(TYPE) instanceof String wireType)) {
                return false;
            }
            try {
                if (
                    !validValue(
                        TelemetryFieldType.fromWire(wireType),
                        field.get(VALUE),
                        field.get(UNIT)
                    )
                ) {
                    return false;
                }
            } catch (IllegalArgumentException invalid) {
                return false;
            }
        }
        return true;
    }

    private static boolean validValue(TelemetryFieldType type, Object value, Object unit) {
        return switch (type) {
            case NUMBER -> !BOOLEAN_UNIT.equals(unit) &&
                value instanceof Number number &&
                Double.isFinite(number.doubleValue()) &&
                Math.abs(number.doubleValue()) <= MAX_NUMBER_MAGNITUDE;
            case DECIMAL -> !BOOLEAN_UNIT.equals(unit) && canonicalDecimal(value).equals(value);
            case POINT -> {
                canonicalPoint(value);
                yield DIMENSIONLESS_UNIT.equals(unit);
            }
            case SPATIAL_REF -> {
                canonicalSpatialRef(value);
                yield DIMENSIONLESS_UNIT.equals(unit);
            }
            case INSTANT -> {
                canonicalInstant(value);
                yield DIMENSIONLESS_UNIT.equals(unit);
            }
            case STRING -> text(value, MAX_TEXT_LENGTH);
            case BOOLEAN -> value instanceof Boolean;
        };
    }

    /** Decimal text is an explicit lossless source contract, independent of legacy JSON numbers. */
    public static String canonicalDecimal(Object value) {
        if (
            !(value instanceof String text) ||
            text.length() > MAX_DECIMAL_TEXT_LENGTH ||
            !EXACT_DECIMAL.matcher(text).matches()
        ) {
            throw new IllegalArgumentException("Invalid exact decimal");
        }
        var number = new BigDecimal(text);
        if (number.precision() > MAX_DECIMAL_PRECISION) {
            throw new IllegalArgumentException("Invalid exact decimal");
        }
        return number.signum() == 0 ? "0" : number.stripTrailingZeros().toPlainString();
    }

    public static Map<String, Double> canonicalPoint(Object value) {
        if (
            !(value instanceof Map<?, ?> point) ||
            !point.keySet().equals(Set.of(GpsMetrics.LONGITUDE_KEY, GpsMetrics.LATITUDE_KEY))
        ) {
            throw new IllegalArgumentException("Invalid WGS84 point");
        }
        return Map.of(
            GpsMetrics.LONGITUDE_KEY,
            coordinate(point.get(GpsMetrics.LONGITUDE_KEY), MAX_LONGITUDE_DEGREES),
            GpsMetrics.LATITUDE_KEY,
            coordinate(point.get(GpsMetrics.LATITUDE_KEY), MAX_LATITUDE_DEGREES)
        );
    }

    private static double coordinate(Object value, int bound) {
        if (
            !(value instanceof Number number) ||
            !Double.isFinite(number.doubleValue()) ||
            Math.abs(number.doubleValue()) > bound
        ) {
            throw new IllegalArgumentException("Invalid WGS84 coordinate");
        }
        // Reject an out-of-range exact decimal even when conversion rounds it to the boundary.
        if (
            number instanceof BigDecimal decimal &&
            decimal.abs().compareTo(BigDecimal.valueOf(bound)) > 0
        ) {
            throw new IllegalArgumentException("Invalid WGS84 coordinate");
        }
        return number.doubleValue() == 0 ? 0 : number.doubleValue();
    }

    public static String canonicalSpatialRef(Object value) {
        if (!(value instanceof String text) || text.length() != CanonicalUuid.TEXT_LENGTH) {
            throw new IllegalArgumentException("Invalid spatial ref");
        }
        var uuid = UUID.fromString(text);
        if (!uuid.toString().equals(text)) {
            throw new IllegalArgumentException("Invalid spatial ref");
        }
        return text;
    }

    public static String canonicalInstant(Object value) {
        if (
            !(value instanceof String text) ||
            text.length() > MAX_INSTANT_TEXT_LENGTH ||
            !text.endsWith("Z")
        ) {
            throw new IllegalArgumentException("Invalid UTC instant");
        }
        try {
            var instant = Instant.parse(text);
            int year = instant.atOffset(ZoneOffset.UTC).getYear();
            if (
                year < MIN_INSTANT_YEAR ||
                year > MAX_INSTANT_YEAR ||
                instant.getNano() % NANOSECONDS_PER_MICROSECOND != 0 ||
                !instant.toString().equals(text)
            ) {
                throw new IllegalArgumentException("Invalid UTC instant");
            }
            return text;
        } catch (DateTimeException invalid) {
            throw new IllegalArgumentException("Invalid UTC instant", invalid);
        }
    }

    public static boolean text(Object value, int max) {
        return (
            value instanceof String text &&
            text.length() <= max &&
            text.chars().noneMatch(Character::isISOControl)
        );
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Map<String, Object>> values(Map<String, Object> metrics) {
        if (!valid(metrics)) {
            throw new IllegalArgumentException("Invalid configured telemetry fields");
        }
        Object value = metrics == null ? null : metrics.get(KEY);
        return value == null ? Map.of() : (Map<String, Map<String, Object>>) value;
    }
}

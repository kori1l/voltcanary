package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Exact duration input units. These are independent of general physical unit dimensions. */
public enum VclDurationUnit {
    MICROSECOND("us", TimeUnit.MICROSECONDS),
    MILLISECOND("ms", TimeUnit.MILLISECONDS),
    SECOND("s", TimeUnit.SECONDS),
    MINUTE("min", TimeUnit.MINUTES),
    HOUR("h", TimeUnit.HOURS);

    private static final Map<String, VclDurationUnit> BY_WIRE = Arrays.stream(values()).collect(
        Collectors.toUnmodifiableMap(VclDurationUnit::wireValue, Function.identity())
    );
    private final String wireValue;
    private final long microseconds;

    VclDurationUnit(String wireValue, TimeUnit unit) {
        this.wireValue = wireValue;
        this.microseconds = unit.toMicros(1);
    }

    @JsonValue
    public String wireValue() {
        return wireValue;
    }

    public long microseconds() {
        return microseconds;
    }

    @JsonCreator
    public static VclDurationUnit fromWire(String value) {
        var result = value == null ? null : BY_WIRE.get(value);
        if (result == null) {
            throw new IllegalArgumentException("Unsupported duration unit");
        }
        return result;
    }

    public static VclDurationUnit parse(String value, String path) {
        try {
            return fromWire(value);
        } catch (IllegalArgumentException failure) {
            throw new VclException("UNIT_MISMATCH", path);
        }
    }
}

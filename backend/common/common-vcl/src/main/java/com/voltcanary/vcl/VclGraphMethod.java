package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonKey;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Graph operations are distinct from scalar and import-conversion methods. */
public enum VclGraphMethod {
    READ_STREAM("read_stream"),
    LOOKUP_ASOF("lookup_asof"),
    FILTER("filter"),
    ZONE_SESSION("zone_session"),
    WINDOW_SESSION("window_session"),
    OBSERVED_WITHIN("observed_within"),
    ABSENT_WITHIN("absent_within"),
    SUSTAINED("sustained"),
    INTERVAL_UNION_WINDOW("interval_union_window"),
    WINDOW_AGGREGATE("window_aggregate"),
    COMPARE("compare"),
    EMIT_ALERT("emit_alert");

    private static final Map<String, VclGraphMethod> BY_WIRE = Arrays.stream(values()).collect(
        Collectors.toUnmodifiableMap(VclGraphMethod::wireValue, Function.identity())
    );
    private final String wireValue;

    VclGraphMethod(String wireValue) {
        this.wireValue = wireValue;
    }

    @JsonValue
    @JsonKey
    public String wireValue() {
        return wireValue;
    }

    @JsonCreator
    public static VclGraphMethod fromWire(String value) {
        var method = value == null ? null : BY_WIRE.get(value);
        if (method == null) throw new IllegalArgumentException("Unsupported graph method");
        return method;
    }

    public boolean matches(JsonNode value) {
        return value != null && value.isTextual() && wireValue.equals(value.textValue());
    }

    public static VclGraphMethod parse(JsonNode value, String path) {
        if (value == null || !value.isTextual()) throw new VclException("METHOD_UNKNOWN", path);
        try {
            return fromWire(value.textValue());
        } catch (IllegalArgumentException failure) {
            throw new VclException("METHOD_UNKNOWN", path);
        }
    }

    /** Preserve textual diagnostics; business dispatch uses the enum itself. */
    @Override
    public String toString() {
        return wireValue;
    }
}

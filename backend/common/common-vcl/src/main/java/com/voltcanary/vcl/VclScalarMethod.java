package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonKey;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Scalar calls are distinct from expression node kinds and graph/import methods. */
public enum VclScalarMethod {
    EQ("eq"),
    NE("ne"),
    LT("lt"),
    LE("le"),
    GT("gt"),
    GE("ge"),
    AND("and"),
    OR("or"),
    NOT("not"),
    IS_KNOWN("is_known"),
    IS_NULL("is_null"),
    ADD("add"),
    SUBTRACT("subtract"),
    MULTIPLY("multiply"),
    DIVIDE("divide"),
    CONVERT_UNIT("convert_unit"),
    DURATION_FROM("duration_from"),
    TEXT_EQ("text_eq"),
    TEXT_PREFIX("text_prefix"),
    DISTANCE_M("distance_m"),
    INSIDE("inside");

    private static final Map<String, VclScalarMethod> BY_WIRE = Arrays.stream(values()).collect(
        Collectors.toUnmodifiableMap(VclScalarMethod::wireValue, Function.identity())
    );
    private final String wireValue;

    VclScalarMethod(String wireValue) {
        this.wireValue = wireValue;
    }

    @JsonValue
    @JsonKey
    public String wireValue() {
        return wireValue;
    }

    @JsonCreator
    public static VclScalarMethod fromWire(String value) {
        var method = value == null ? null : BY_WIRE.get(value);
        if (method == null) throw new IllegalArgumentException("Unsupported scalar method");
        return method;
    }

    public boolean matches(JsonNode value) {
        return value != null && value.isTextual() && wireValue.equals(value.textValue());
    }

    public static VclScalarMethod parse(JsonNode value, String path) {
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

package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonKey;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Declared import conversions, independent of scalar and graph calls. */
public enum VclImportConversionMethod {
    IDENTITY("identity"),
    PARSE_INT64("parse_int64"),
    PARSE_DECIMAL("parse_decimal"),
    PARSE_BOOLEAN(VclBooleanTokens.METHOD),
    PARSE_DATE("parse_date"),
    PARSE_INSTANT("parse_instant"),
    PARSE_DURATION("parse_duration"),
    CONVERT_UNIT("convert_unit"),
    RESOLVE_REF("resolve_ref");

    private static final Map<String, VclImportConversionMethod> BY_WIRE = Arrays.stream(
        values()
    ).collect(
        Collectors.toUnmodifiableMap(VclImportConversionMethod::wireValue, Function.identity())
    );
    private final String wireValue;

    VclImportConversionMethod(String wireValue) {
        this.wireValue = wireValue;
    }

    @JsonValue
    @JsonKey
    public String wireValue() {
        return wireValue;
    }

    @JsonCreator
    public static VclImportConversionMethod fromWire(String value) {
        var method = value == null ? null : BY_WIRE.get(value);
        if (method == null) throw new IllegalArgumentException(
            "Unsupported import conversion method"
        );
        return method;
    }

    public boolean matches(JsonNode value) {
        return value != null && value.isTextual() && wireValue.equals(value.textValue());
    }

    public static VclImportConversionMethod parse(JsonNode value, String path) {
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

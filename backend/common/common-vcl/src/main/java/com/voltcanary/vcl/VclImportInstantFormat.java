package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonKey;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Import timestamp formats. */
public enum VclImportInstantFormat {
    RFC3339_OFFSET("RFC3339_OFFSET"),
    LOCAL_DATE_TIME("YYYY-MM-DD HH:mm:ss");

    private static final Map<String, VclImportInstantFormat> BY_WIRE = Arrays.stream(
        values()
    ).collect(Collectors.toUnmodifiableMap(VclImportInstantFormat::wireValue, Function.identity()));
    private final String wireValue;

    VclImportInstantFormat(String wireValue) {
        this.wireValue = wireValue;
    }

    @JsonValue
    @JsonKey
    public String wireValue() {
        return wireValue;
    }

    @JsonCreator
    public static VclImportInstantFormat fromWire(String value) {
        var method = value == null ? null : BY_WIRE.get(value);
        if (method == null) throw new IllegalArgumentException(
            "Unsupported import timestamp format"
        );
        return method;
    }

    public boolean matches(JsonNode value) {
        return value != null && value.isTextual() && wireValue.equals(value.textValue());
    }

    public static VclImportInstantFormat parse(JsonNode value, String path) {
        if (value == null || !value.isTextual()) throw new VclException("FORMAT_INVALID", path);
        try {
            return fromWire(value.textValue());
        } catch (IllegalArgumentException failure) {
            throw new VclException("FORMAT_INVALID", path);
        }
    }

    /** Preserve textual diagnostics; business dispatch uses the enum itself. */
    @Override
    public String toString() {
        return wireValue;
    }
}

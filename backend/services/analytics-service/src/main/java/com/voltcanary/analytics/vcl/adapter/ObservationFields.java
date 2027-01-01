package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.analytics.vcl.VclWindowSessionKernel;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclObservationKnowledge;
import com.voltcanary.vcl.VclType;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Reads the typed fields of one stored observation. */
final class ObservationFields {

    private ObservationFields() {}

    static JsonNode field(JsonNode observation, String id) {
        for (var field : observation.path("fields")) {
            if (id.equals(field.path("fieldId").textValue())) {
                return field;
            }
        }
        throw new VclException("WINDOW_INPUT_FIELD_MISSING", "");
    }

    static ScalarValue value(JsonNode field, UUID eventId) {
        if (VclObservationKnowledge.UNKNOWN.name().equals(field.path("knowledge").textValue())) {
            return ScalarValue.unknown("AGGREGATE_INPUT_UNKNOWN", List.of(eventId));
        }
        var literal = JsonNodeFactory.instance
            .objectNode()
            .put("type", field.path("type").textValue());
        if (ScalarValue.hasType(field, VclType.Kind.DECIMAL)) {
            literal.put("unit", field.path("unit").textValue());
        }
        literal.set("value", field.path("value"));
        return ScalarValue.known(RuleCompilationSnapshot.PARSER, literal.toString());
    }

    static Map<UUID, ScalarValue> all(JsonNode event, UUID id) {
        var fields = new LinkedHashMap<UUID, ScalarValue>();
        event
            .path("fields")
            .forEach(field ->
                fields.put(UUID.fromString(field.path("fieldId").textValue()), value(field, id))
            );
        return fields;
    }

    static String identity(JsonNode event, UUID field, UUID observation) {
        var value = value(field(event, field.toString()), observation);
        return value.status() == ScalarValue.Status.OK && !value.isNull()
            ? VclWindowSessionKernel.identity(value)
            : null;
    }
}

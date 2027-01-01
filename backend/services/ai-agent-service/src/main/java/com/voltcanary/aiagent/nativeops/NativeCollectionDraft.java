package com.voltcanary.aiagent.nativeops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.vcl.VclDocument;
import com.voltcanary.vcl.VclParser;
import com.voltcanary.vcl.VclReferenceResourceKind;
import com.voltcanary.vcl.VclUnits;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.StreamSupport;

/** Authoring projection of the existing /data form; symbolic keys never enter executable VCL. */
public final class NativeCollectionDraft {

    public static final String PROFILE = "native-table-authoring-1";
    private static final int MAX_INDEXES = 8;
    private static final int MAX_BUSINESS_KEYS = 8;
    private static final int MAX_FIELDS = 64;
    private static final int MAX_CHOICES = 64;
    private static final int MAX_CHOICE_CODE_POINTS = 256;
    private static final int MAX_CHOICES_TEXT_LENGTH = MAX_CHOICES * (MAX_CHOICE_CODE_POINTS + 1);
    private static final int MAX_LABEL_LENGTH = 80;
    private static final int MAX_UNIT_LENGTH = 32;
    private static final int TEXT_MAX_LENGTH = 120;
    private static final int DECIMAL_PRECISION = 18;
    private static final int DECIMAL_SCALE = 3;
    private final JsonNode value;

    public NativeCollectionDraft(
        JsonNode proposal,
        ProtocolValidator validator,
        ObjectMapper mapper
    ) {
        validator.validateRegistered(schema(mapper), proposal);
        value = proposal.deepCopy();
        var keys = new HashSet<String>();
        int indexes = 0;
        int businessKeys = 0;
        for (var field : value.path("fields")) {
            require(keys.add(field.path("key").asText()), "NATIVE_FIELD_KEY_DUPLICATE");
            NativeCollectionFieldType type = NativeCollectionFieldType.valueOf(
                field.path("type").asText()
            );
            String unit = field.path("unit").asText();
            if (type.numeric()) {
                VclUnits.standard().require(unit, "");
            } else {
                require(unit.equals("1"), "NATIVE_FIELD_UNIT_INVALID");
            }
            require(
                field.has("choices") == (type == NativeCollectionFieldType.ENUM),
                "NATIVE_FIELD_CHOICES_INVALID"
            );
            require(
                field.has("reference") == (type == NativeCollectionFieldType.REF),
                "NATIVE_FIELD_REFERENCE_INVALID"
            );
            if (type == NativeCollectionFieldType.ENUM) {
                choices(field);
            }
            if (field.path("indexed").asBoolean()) {
                require(type.indexEligible(), "NATIVE_INDEX_TYPE_INVALID");
                indexes++;
            }
            if (field.path("businessKey").asBoolean()) {
                businessKeys++;
                require(
                    !field.path("nullable").asBoolean() && type.businessKeyEligible(),
                    "NATIVE_KEY_TYPE_INVALID"
                );
            }
        }
        require(
            indexes <= MAX_INDEXES && businessKeys <= MAX_BUSINESS_KEYS,
            "NATIVE_INDEX_KEY_LIMIT"
        );
    }

    public JsonNode value() {
        return value.deepCopy();
    }

    public List<String> fieldKeys() {
        return StreamSupport.stream(value.path("fields").spliterator(), false)
            .map(field -> field.path("key").asText())
            .toList();
    }

    public VclDocument document(UUID datasetId, Map<String, UUID> fieldIds, ObjectMapper mapper) {
        require(
            fieldIds.keySet().equals(Set.copyOf(fieldKeys())) &&
                Set.copyOf(fieldIds.values()).size() == fieldIds.size(),
            "NATIVE_RESERVED_FIELDS_CHANGED"
        );
        var document = mapper.createObjectNode().put("language", "VCL/1").put("kind", "COLLECTION");
        var spec = document
            .putObject("spec")
            .put("id", datasetId.toString())
            .put("revision", 1)
            .put("label", value.path("label").asText());
        var fields = spec.putArray("fields");
        var keyIds = spec.putArray("keyFieldIds");
        var storage = spec
            .putObject("storage")
            .put("mode", "NATIVE")
            .put("history", value.path("history").asBoolean() ? "REVISIONS" : "NONE");
        var indexes = storage.putArray("indexedFieldIds");
        for (var field : value.path("fields")) {
            String id = fieldIds.get(field.path("key").asText()).toString();
            NativeCollectionFieldType type = NativeCollectionFieldType.valueOf(
                field.path("type").asText()
            );
            var target = fields
                .addObject()
                .put("id", id)
                .put("label", field.path("label").asText())
                .put("type", type.name())
                .put("nullable", field.path("nullable").asBoolean());
            if (type == NativeCollectionFieldType.TEXT) {
                target.put("maxLength", TEXT_MAX_LENGTH);
            }
            if (type == NativeCollectionFieldType.DECIMAL) {
                target.put("precision", DECIMAL_PRECISION).put("scale", DECIMAL_SCALE);
            }
            if (type.numeric()) {
                target.put("unit", field.path("unit").asText());
            }
            if (type == NativeCollectionFieldType.ENUM) {
                choices(field).forEach(target.putArray("values")::add);
            }
            if (type == NativeCollectionFieldType.REF) {
                var reference = field.path("reference");
                if (
                    NativeReferenceKind.valueOf(reference.path("kind").asText()) ==
                    NativeReferenceKind.SELF
                ) {
                    target
                        .putObject("target")
                        .put("kind", NativeReferenceKind.DATASET.name())
                        .put("datasetId", datasetId.toString());
                } else {
                    target.set("target", reference.deepCopy());
                }
            }
            if (field.path("businessKey").asBoolean()) {
                keyIds.add(id);
            }
            if (field.path("indexed").asBoolean()) {
                indexes.add(id);
            }
        }
        return new VclParser().parse(document.toString());
    }

    public static ObjectNode schema(ObjectMapper mapper) {
        var schema = mapper
            .createObjectNode()
            .put("type", "object")
            .put("additionalProperties", false);
        schema.putArray("required").add("label").add("fields").add("history");
        var properties = schema.putObject("properties");
        properties
            .putObject("label")
            .put("type", "string")
            .put("minLength", 1)
            .put("maxLength", MAX_LABEL_LENGTH);
        properties.putObject("history").put("type", "boolean");
        var field = properties
            .putObject("fields")
            .put("type", "array")
            .put("minItems", 1)
            .put("maxItems", MAX_FIELDS)
            .putObject("items")
            .put("type", "object")
            .put("additionalProperties", false);
        field
            .putArray("required")
            .add("key")
            .add("label")
            .add("type")
            .add("nullable")
            .add("unit")
            .add("indexed")
            .add("businessKey");
        var fields = field.putObject("properties");
        fields
            .putObject("key")
            .put("type", "string")
            .put("pattern", "^[A-Za-z][A-Za-z0-9_]{0,63}$");
        fields
            .putObject("label")
            .put("type", "string")
            .put("minLength", 1)
            .put("maxLength", MAX_LABEL_LENGTH);
        var types = fields.putObject("type").put("type", "string").putArray("enum");
        Arrays.stream(NativeCollectionFieldType.values())
            .map(Enum::name)
            .sorted()
            .forEach(types::add);
        fields
            .putObject("unit")
            .put("type", "string")
            .put("minLength", 1)
            .put("maxLength", MAX_UNIT_LENGTH);
        fields
            .putObject("choices")
            .put("type", "string")
            .put("minLength", 1)
            .put("maxLength", MAX_CHOICES_TEXT_LENGTH);
        var variants = fields.putObject("reference").putArray("oneOf");
        referenceVariant(variants.addObject(), NativeReferenceKind.SELF, null);
        var dataset = referenceVariant(
            variants.addObject(),
            NativeReferenceKind.DATASET,
            "datasetId"
        );
        dataset
            .putObject("datasetId")
            .put("type", "string")
            .put("pattern", "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");
        var resource = referenceVariant(
            variants.addObject(),
            NativeReferenceKind.RESOURCE,
            "resourceKind"
        );
        var resourceKinds = resource
            .putObject("resourceKind")
            .put("type", "string")
            .putArray("enum");
        Arrays.stream(VclReferenceResourceKind.values())
            .map(Enum::name)
            .forEach(resourceKinds::add);
        for (String flag : List.of("nullable", "indexed", "businessKey")) {
            fields.putObject(flag).put("type", "boolean");
        }
        return schema;
    }

    private static ObjectNode referenceVariant(
        ObjectNode variant,
        NativeReferenceKind kind,
        String property
    ) {
        variant.put("type", "object").put("additionalProperties", false);
        var required = variant.putArray("required").add("kind");
        if (property != null) {
            required.add(property);
        }
        var properties = variant.putObject("properties");
        properties.putObject("kind").put("const", kind.name());
        return properties;
    }

    private static List<String> choices(JsonNode field) {
        var values = Arrays.stream(field.path("choices").textValue().split("\\r?\\n", -1))
            .filter(value -> !value.isBlank())
            .toList();
        require(
            !values.isEmpty() &&
                values.size() <= MAX_CHOICES &&
                new HashSet<>(values).size() == values.size() &&
                values
                    .stream()
                    .allMatch(
                        value -> value.codePointCount(0, value.length()) <= MAX_CHOICE_CODE_POINTS
                    ),
            "NATIVE_FIELD_CHOICES_INVALID"
        );
        return values;
    }

    private static void require(boolean condition, String code) {
        if (!condition) {
            throw new IllegalArgumentException(code);
        }
    }

    @Override
    public String toString() {
        return "NativeCollectionDraft[profile=" + PROFILE + "]";
    }
}

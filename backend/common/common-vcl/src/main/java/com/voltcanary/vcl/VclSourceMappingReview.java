package com.voltcanary.vcl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.util.UUID;

/** Canonical identity of a source mapping reviewed through the owner API. */
public final class VclSourceMappingReview {

    public static final String REVIEWED_BOOLEAN_MAPPINGS = "reviewedBooleanMappings";
    private static final String DIGEST_PROFILE = "SOURCE_MAPPING_PREVIEW/1";
    private static final int IDENTITY_FIELD_COUNT = 1;
    public static final int MAX_SAMPLE_TEXT_CODE_POINTS = 512;

    private VclSourceMappingReview() {}

    public static String digest(
        String definitionDigest,
        String accessScopeDigest,
        UUID fieldId,
        JsonNode conversion
    ) {
        return VclCanonical.sha256(
            DIGEST_PROFILE +
                "\n" +
                definitionDigest +
                "\n" +
                accessScopeDigest +
                "\n" +
                fieldId +
                "\n" +
                VclCanonical.encode(conversion)
        );
    }

    public static JsonNode convert(VclSourceFieldType type, JsonNode conversion, JsonNode sample) {
        if (
            (type == VclSourceFieldType.BOOLEAN && !sample.isBoolean()) ||
            (type == VclSourceFieldType.TEXT &&
                (!sample.isTextual() ||
                    sample.textValue().codePointCount(0, sample.textValue().length()) >
                        MAX_SAMPLE_TEXT_CODE_POINTS))
        ) {
            throw new VclException("MAPPING_SAMPLE_TYPE_MISMATCH", "/sample");
        }
        var result = JsonNodeFactory.instance.objectNode();
        if (
            conversion.isObject() &&
            conversion.size() == IDENTITY_FIELD_COUNT &&
            VclSourceMappingMethod.IDENTITY.matches(conversion.path("method"))
        ) {
            return result.put("type", type.name()).set("value", sample.deepCopy());
        }
        if (type != VclSourceFieldType.TEXT) throw new VclException(
            "CONVERSION_TYPE_MISMATCH",
            "/conversion"
        );
        var tokens = VclBooleanTokens.parse(conversion, "/conversion");
        return result
            .put("type", VclSourceFieldType.BOOLEAN.name())
            .put("value", tokens.evaluate(sample.textValue(), "/sample"));
    }
}

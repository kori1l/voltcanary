package com.voltcanary.vcl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class VclReferenceTargetTest {

    private static final UUID DATASET_ID = UUID.fromString("abcdefab-1234-0000-0000-123456789abc");
    private static final UUID OTHER_DATASET_ID = UUID.fromString(
        "abcdefab-1234-0000-0000-123456789abd"
    );
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void languageGrammarAndResourceVocabularyStayAligned() throws Exception {
        try (
            var stream = getClass().getResourceAsStream(
                "/vcl/configurable-operations-language.schema.json"
            )
        ) {
            JsonNode schema = mapper.readTree(stream);
            var advertised = new LinkedHashSet<String>();
            collectResourceKinds(schema, advertised);
            assertEquals(
                new LinkedHashSet<>(
                    Arrays.stream(VclReferenceResourceKind.values()).map(Enum::name).toList()
                ),
                advertised
            );
        }
    }

    @Test
    void preservesStoredTypeKeyAndRoundTripsWholeType() throws Exception {
        var target = VclReferenceTarget.dataset(DATASET_ID);
        assertEquals("DATASET:abcdefab-1234-0000-0000-123456789abc", target.toString());
        assertEquals(
            "\"DATASET:abcdefab-1234-0000-0000-123456789abc\"",
            mapper.writeValueAsString(target)
        );
        assertEquals(
            target,
            mapper.readValue(mapper.writeValueAsString(target), VclReferenceTarget.class)
        );
        var type = new VclType(VclType.Kind.REF, false, "1", target);
        assertEquals(type, mapper.readValue(mapper.writeValueAsString(type), VclType.class));
        for (var kind : VclReferenceResourceKind.values()) {
            var resource = VclReferenceTarget.resource(kind);
            assertEquals(resource, VclReferenceTarget.from(resource.json()));
            assertEquals(
                resource,
                mapper.readValue(mapper.writeValueAsString(resource), VclReferenceTarget.class)
            );
        }
    }

    @Test
    void canonicalUuidShapeAllowsUppercaseAndVersionZeroButRejectsShortGroups() throws Exception {
        assertEquals(
            VclReferenceTarget.dataset(DATASET_ID),
            VclReferenceTarget.from(
                mapper.readTree(
                    """
                    {"kind":"DATASET","datasetId":"ABCDEFAB-1234-0000-0000-123456789ABC"}
                    """
                )
            )
        );
        assertThrows(IllegalArgumentException.class, () ->
            VclReferenceTarget.fromTypeKey("DATASET:1-1-1-1-1")
        );
    }

    @Test
    void rejectsUnknownKindsAndForeignTargetFields() throws Exception {
        for (String json : Set.of(
            "{\"kind\":\"OTHER\",\"resourceKind\":\"DEVICE\"}",
            "{\"kind\":\"RESOURCE\",\"resourceKind\":\"TEAM\"}",
            "{\"kind\":\"RESOURCE\",\"resourceKind\":\"DEVICE\",\"datasetId\":null}",
            "{\"kind\":\"RESOURCE\"}",
            "null"
        )) {
            JsonNode target = mapper.readTree(json);
            assertThrows(IllegalArgumentException.class, () -> VclReferenceTarget.from(target));
        }
        assertThrows(IllegalArgumentException.class, () ->
            VclReferenceTarget.fromTypeKey("OTHER:DEVICE")
        );
    }

    @Test
    void referenceCompatibilityUsesBothTargetDomainAndIdentity() throws Exception {
        var dataset = new VclType(
            VclType.Kind.REF,
            false,
            "1",
            VclReferenceTarget.dataset(DATASET_ID)
        );
        var anotherDataset = new VclType(
            VclType.Kind.REF,
            false,
            "1",
            VclReferenceTarget.dataset(OTHER_DATASET_ID)
        );
        var spatial = new VclType(VclType.Kind.REF, false, "1", VclReferenceTarget.SPATIAL_FEATURE);
        assertEquals(
            "REF_TYPE_MISMATCH",
            assertThrows(VclException.class, () -> dataset.compatible(anotherDataset, "")).code()
        );
        assertEquals(
            "REF_TYPE_MISMATCH",
            assertThrows(VclException.class, () -> dataset.compatible(spatial, "")).code()
        );
        dataset.compatible(new VclType(VclType.Kind.REF, true, "1", null), "");
        assertNull(
            VclType.from(mapper.readTree("{\"type\":\"TEXT\",\"nullable\":true}")).referenceTarget()
        );
    }

    private static void collectResourceKinds(JsonNode node, Set<String> kinds) {
        if (node.isObject() && node.has("resourceKind")) {
            node.path("resourceKind")
                .path("enum")
                .forEach(value -> kinds.add(value.asText()));
        }
        node.forEach(child -> collectResourceKinds(child, kinds));
    }
}

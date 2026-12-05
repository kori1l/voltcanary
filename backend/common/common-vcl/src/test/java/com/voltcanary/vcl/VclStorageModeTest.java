package com.voltcanary.vcl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VclStorageModeTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void storageAndHistoryVocabulariesMatchCollectionGrammar() throws Exception {
        try (
            var input = getClass().getResourceAsStream(
                "/vcl/configurable-operations-language.schema.json"
            )
        ) {
            var schema = mapper.readTree(input);
            var modes = new LinkedHashSet<String>();
            var history = new LinkedHashSet<String>();
            for (var variant : schema.at("/$defs/Collection/properties/storage/oneOf")) {
                modes.add(variant.at("/properties/mode/const").asText());
                variant
                    .at("/properties/history/enum")
                    .forEach(value -> history.add(value.asText()));
            }
            assertEquals(
                Set.copyOf(Arrays.stream(VclStorageMode.values()).map(Enum::name).toList()),
                modes
            );
            assertEquals(
                Set.copyOf(Arrays.stream(VclHistoryMode.values()).map(Enum::name).toList()),
                history
            );
        }
    }

    @Test
    void missingOrUnknownModeNeverDefaultsToNativeOrExternal() {
        var missing = JsonNodeFactory.instance.missingNode();
        assertFalse(VclStorageMode.EXTERNAL.matches(missing));
        assertFalse(VclStorageMode.NATIVE.matches(missing));
        assertEquals(
            "TARGET_MODE_MISMATCH",
            assertThrows(VclException.class, () -> VclStorageMode.parse(missing, "")).code()
        );
        assertThrows(VclException.class, () ->
            VclStorageMode.parse(JsonNodeFactory.instance.textNode("OTHER"), "")
        );
    }

    @Test
    void externalOpaqueTextKeysStayUnnormalizedInBothDocumentAndSpecProfiles() {
        String decomposed = "e\u0301";
        for (var mode : VclStorageMode.values()) {
            ObjectNode spec = mapper.createObjectNode();
            spec.putObject("targetPrecondition").put("mode", mode.name());
            spec.putArray("key")
                .addObject()
                .putObject("literal")
                .put("type", VclType.Kind.TEXT.name())
                .put("value", decomposed);
            spec.putArray("values")
                .addObject()
                .putObject("literal")
                .put("type", VclType.Kind.TEXT.name())
                .put("value", decomposed);
            String expectedKey =
                mode == VclStorageMode.EXTERNAL
                    ? decomposed
                    : Normalizer.normalize(decomposed, Normalizer.Form.NFC);
            var normalizedSpec = VclValues.normalized(spec);
            assertEquals(expectedKey, normalizedSpec.at("/key/0/literal/value").asText());
            assertEquals(
                Normalizer.normalize(decomposed, Normalizer.Form.NFC),
                normalizedSpec.at("/values/0/literal/value").asText()
            );
            ObjectNode document = mapper.createObjectNode().set("spec", spec);
            assertEquals(normalizedSpec, VclValues.normalized(document).path("spec"));
        }
    }
}

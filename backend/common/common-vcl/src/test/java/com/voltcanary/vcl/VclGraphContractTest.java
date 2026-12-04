package com.voltcanary.vcl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class VclGraphContractTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private static final String NODE_JSON = """
    {"id":"source","method":"read_stream","inputs":{},"config":{},
     "outputKind":"EVENT","fields":{},"sessionId":null}
    """;

    @Test
    void typedGraphAndOperatorMapRetainCanonicalWireBytes() throws Exception {
        var node = mapper.readValue(NODE_JSON, VclCompilation.Node.class);
        assertEquals(VclGraphMethod.READ_STREAM, node.method());
        assertEquals(VclGraphOutputKind.EVENT, node.outputKind());
        var envelope = mapper.createObjectNode();
        envelope.set("node", mapper.valueToTree(node));
        envelope.set(
            "operatorVersions",
            mapper.valueToTree(Map.of(VclGraphMethod.READ_STREAM, "fixture-v1"))
        );
        assertEquals(
            "6586493a6c96d7d2df14adf39bd6374dd3f6cb0dda1f9322a92b2bb37e56d132",
            VclCanonical.sha256(VclCanonical.encode(envelope))
        );
        assertEquals("fixture-v1", envelope.at("/operatorVersions/read_stream").textValue());
        var versions = mapper.readValue(
            "{\"read_stream\":\"fixture-v1\"}",
            new TypeReference<Map<VclGraphMethod, String>>() {}
        );
        assertEquals(Map.of(VclGraphMethod.READ_STREAM, "fixture-v1"), versions);
    }

    @Test
    void actualIrDecoderRejectsUnknownOrdinalAndMissingMethodOrOutput() throws Exception {
        for (String key : List.of("method", "outputKind")) {
            for (String invalid : List.of("0", "true", "null", "\"unsupported\"")) {
                ObjectNode value = (ObjectNode) mapper.readTree(NODE_JSON);
                value.set(key, mapper.readTree(invalid));
                assertThrows(JsonMappingException.class, () ->
                    mapper.treeToValue(value, VclCompilation.Node.class)
                );
            }
        }
        for (String invalid : List.of("READ_STREAM", "read_stream ", "eq", "0")) {
            assertThrows(JsonMappingException.class, () ->
                mapper.readValue(
                    "{\"" + invalid + "\":\"fixture-v1\"}",
                    new TypeReference<Map<VclGraphMethod, String>>() {}
                )
            );
        }
    }

    @Test
    void operatorRegistryProjectsExactlyTheClosedGraphVocabulary() {
        var registry = new VclRegistry(new VclParser());
        assertEquals(EnumSet.allOf(VclGraphMethod.class), registry.operators().keySet());
        var methods = registry.capabilities().path("operators");
        assertEquals("absent_within", methods.get(0).path("method").textValue());
        assertEquals(
            "zone_session",
            methods
                .get(methods.size() - 1)
                .path("method")
                .textValue()
        );
    }
}

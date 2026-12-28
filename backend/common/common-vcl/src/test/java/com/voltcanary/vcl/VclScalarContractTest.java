package com.voltcanary.vcl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class VclScalarContractTest {

    private static final UUID FIELD = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final String EXPRESSION = """
    {"op":"CALL","method":"add","args":[
      {"op":"CONST","literal":{"type":"INT64","value":"1"}},
      {"op":"FIELD","fieldId":"00000000-0000-0000-0000-000000000001"}]}
    """;
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void enumWireValuesRemainExactAsJsonValuesAndMapKeys() throws Exception {
        var values = Map.of(
            VclScalarMethod.ADD,
            "add",
            VclImportConversionMethod.PARSE_DECIMAL,
            "parse_decimal",
            VclImportDecimalSeparator.COMMA,
            ",",
            VclImportInstantFormat.LOCAL_DATE_TIME,
            "YYYY-MM-DD HH:mm:ss"
        );
        for (var entry : values.entrySet()) {
            assertEquals(entry.getValue(), mapper.valueToTree(entry.getKey()).textValue());
            assertEquals(
                "value",
                mapper
                    .valueToTree(Map.of(entry.getKey(), "value"))
                    .path(entry.getValue())
                    .textValue()
            );
        }
    }

    @Test
    void actualCompilerKeepsCallMethodSeparateFromFieldAndConstantNodes() {
        var parser = new VclParser();
        var compiler = new VclScalarCompiler(parser, new VclRegistry(parser), VclUnits.standard());
        var fields = Map.of(FIELD, new VclType(VclType.Kind.INT64, false, "1", null));
        var root = compiler.compile(EXPRESSION, fields, metadata()).root();
        assertEquals(VclExpressionOperation.CALL, root.operation());
        assertEquals(VclScalarMethod.ADD, root.method());
        assertEquals(VclExpressionOperation.CONST, root.arguments().getFirst().operation());
        assertEquals(VclExpressionOperation.FIELD, root.arguments().getLast().operation());
        assertEquals(FIELD, root.arguments().getLast().fieldId());
        assertThrows(IllegalStateException.class, () -> root.arguments().getFirst().method());
        assertThrows(VclException.class, () ->
            compiler.compile(EXPRESSION.replace("\"add\"", "\"read_stream\""), fields, metadata())
        );
    }

    @Test
    void scalarRegistryAndJsonKeepExactMethodNamesAndCanonicalDescriptor() throws Exception {
        var registry = new VclRegistry(new VclParser());
        assertEquals(EnumSet.allOf(VclScalarMethod.class), registry.scalars().keySet());
        var add = mapper.valueToTree(registry.scalars().get(VclScalarMethod.ADD));
        assertEquals("add", add.path("name").textValue());
        assertEquals(
            "01e4a2e1833e289e78deaaf0cb81d97a09a6eb931f37d491907c6c5049e370ec",
            VclCanonical.sha256(VclCanonical.encode(add))
        );
        for (String invalid : List.of("0", "true", "\"ADD\"", "\"read_stream\"")) {
            assertThrows(JsonMappingException.class, () ->
                mapper.readValue(invalid, VclScalarMethod.class)
            );
        }
        assertEquals(
            "add",
            registry.capabilities().path("scalars").get(0).path("method").textValue()
        );
    }

    @Test
    void durationFactorsAreExactAndUnsupportedUnitsFailAtTheBoundary() {
        assertEquals(1L, VclDurationUnit.fromWire("us").microseconds());
        assertEquals(1000L, VclDurationUnit.fromWire("ms").microseconds());
        assertEquals(1_000_000L, VclDurationUnit.fromWire("s").microseconds());
        assertEquals(60_000_000L, VclDurationUnit.fromWire("min").microseconds());
        assertEquals(3_600_000_000L, VclDurationUnit.fromWire("h").microseconds());
        assertThrows(VclException.class, () -> VclDurationUnit.parse("day", ""));
        assertThrows(IllegalArgumentException.class, () -> VclDurationUnit.fromWire("MINUTE"));
    }

    private static VclMetadata metadata() {
        return new VclMetadata() {
            public String accessScopeDigest() {
                return "a".repeat(64);
            }

            public Optional<Snapshot> dataset(UUID id, long revision) {
                return Optional.empty();
            }

            public Optional<Snapshot> binding(UUID id, long revision) {
                return Optional.empty();
            }

            public boolean permits(Resource kind, UUID id) {
                return false;
            }
        };
    }
}

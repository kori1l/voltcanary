package com.voltcanary.common.events.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class VariableProtocolWireTest {

    private final ObjectMapper mapper = new ObjectMapper();

    static Stream<Arguments> invalidValues() {
        return Stream.of(VariableOrigin.class, VariableOperation.class, VariableUnit.class).flatMap(
            type ->
                Stream.of("0", "1", "true", "1.0", "\"0\"", "\"CALL\"", "\"UNSUPPORTED\"").map(
                    value -> Arguments.of(type, value)
                )
        );
    }

    @Test
    void retainsEveryOriginalUnitSymbolIncludingEmptyAndTemperatureAliases() throws Exception {
        var symbols = List.of(
            "",
            "C",
            "°C",
            "F",
            "°F",
            "K",
            "V",
            "A",
            "W",
            "Wh",
            "kW",
            "kWh",
            "%",
            "ratio",
            "s",
            "h",
            "km/h",
            "mm/s",
            "dBm"
        );
        assertThat(
            Stream.of(VariableUnit.values()).map(VariableUnit::symbol).toList()
        ).containsExactlyElementsOf(symbols);
        for (String symbol : symbols) {
            String json = mapper.writeValueAsString(symbol);
            assertThat(
                mapper.writeValueAsString(mapper.readValue(json, VariableUnit.class))
            ).isEqualTo(json);
        }
    }

    @ParameterizedTest
    @MethodSource("invalidValues")
    void rejectsOrdinalsAndUnknownNames(Class<?> type, String value) {
        assertThatThrownBy(() -> mapper.readValue(value, type)).isInstanceOf(
            JsonMappingException.class
        );
    }

    @Test
    void preservesTheOriginalContractBytesAndDigest() throws Exception {
        String original;
        try (var input = getClass().getResourceAsStream("/variable-protocol-v1.json")) {
            original = new String(input.readAllBytes(), StandardCharsets.UTF_8).strip();
        }
        var contract = mapper.readValue(original, VariableContract.class);
        String encoded = mapper.writeValueAsString(contract);
        assertThat(encoded).isEqualTo(original);
        assertThat(
            HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(
                    encoded.getBytes(StandardCharsets.UTF_8)
                )
            )
        ).isEqualTo("fb0a76bf216f29a9147732c5fc244fbd6f7b8c0046dd2d8dfddebc1498a8c572");
    }

    @Test
    void keepsTheIndependentOriginAndOperationVocabularies() {
        assertThat(Stream.of(VariableOrigin.values()).map(Enum::name).toList()).containsExactly(
            "OBSERVED",
            "DERIVED"
        );
        assertThat(Stream.of(VariableOperation.values()).map(Enum::name).toList()).containsExactly(
            "INPUT",
            "CONSTANT",
            "CONVERT",
            "ADD",
            "SUBTRACT",
            "MULTIPLY",
            "DIVIDE"
        );
    }

    @Test
    void rejectsAnUnsafeOperationAtTheActualAstDecoder() {
        assertThatThrownBy(() ->
            mapper.readValue("{\"op\":\"CALL\",\"alias\":\"http\"}", VariableExpression.class)
        ).isInstanceOf(JsonMappingException.class);
    }
}

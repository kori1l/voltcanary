package com.voltcanary.device.configurable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.device.configurable.domain.NativeGenerationStatus;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NativeGenerationStatusTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void preservesThePublishedGenerationVocabulary() throws Exception {
        var names = List.of("PROVISIONING", "READY", "ACTIVE", "RETIRED", "ARCHIVED");
        assertEquals(
            names,
            Arrays.stream(NativeGenerationStatus.values()).map(Enum::name).toList()
        );
        for (String name : names) {
            var json = mapper.writeValueAsString(name);
            assertEquals(
                json,
                mapper.writeValueAsString(mapper.readValue(json, NativeGenerationStatus.class))
            );
        }
    }

    @ParameterizedTest
    @ValueSource(
        strings = { "0", "1", "true", "1.0", "\"0\"", "\"SUCCEEDED\"", "\"FAILED\"", "\"active\"" }
    )
    void rejectsOrdinalsAndStatesFromOtherLifecycles(String json) {
        assertThrows(JsonMappingException.class, () ->
            mapper.readValue(json, NativeGenerationStatus.class)
        );
    }
}

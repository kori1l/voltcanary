package com.voltcanary.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.dashboard.domain.DashboardStatus;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DashboardStatusWireTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @ParameterizedTest
    @ValueSource(strings = { "ACTIVE", "ARCHIVED" })
    void preservesNamedStates(String name) throws Exception {
        var encoded = mapper.writeValueAsString(name);
        assertThat(
            mapper.writeValueAsString(mapper.readValue(encoded, DashboardStatus.class))
        ).isEqualTo(encoded);
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "1", "true", "1.0", "\"0\"", "\"ALL\"", "\"active\"" })
    void rejectsOrdinalsAndCatalogOnlyValues(String json) {
        assertThatThrownBy(() -> mapper.readValue(json, DashboardStatus.class)).isInstanceOf(
            JsonMappingException.class
        );
    }
}

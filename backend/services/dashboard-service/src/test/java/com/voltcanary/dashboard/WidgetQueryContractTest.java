package com.voltcanary.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.dashboard.contract.MatrixColumn;
import com.voltcanary.dashboard.contract.QueryTypes;
import com.voltcanary.dashboard.domain.DashboardDefinition.Widget;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.query.WidgetManifests;
import com.voltcanary.dashboard.query.WidgetQueryDecoder;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class WidgetQueryContractTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final WidgetQueryDecoder decoder = new WidgetQueryDecoder(mapper);
    private final WidgetManifests manifests = new WidgetManifests();

    private QueryTypes.Config decode(JsonNode query) {
        var widget = new Widget(
            "matrix",
            "location-matrix",
            1,
            "Matrix",
            null,
            query,
            null,
            null,
            null
        );
        return decoder.config(widget, manifests.find("location-matrix", 1).orElseThrow());
    }

    @ParameterizedTest
    @CsvSource({
        "registered,REGISTERED",
        "freshness,FRESHNESS",
        "risk,RISK",
        "activeIncidents,ACTIVE_INCIDENTS",
        "criticalIncidents,CRITICAL_INCIDENTS",
        "energy,ENERGY",
    })
    void typedColumnsRetainIndependentWireNames(
        String wire,
        MatrixColumn expected
    ) throws Exception {
        var input = mapper.readTree("{\"columns\":[\"" + wire + "\"]}");
        var config = decode(input);
        assertThat(config.columns()).containsExactly(expected);
        assertThat(mapper.valueToTree(config).path("columns")).isEqualTo(input.path("columns"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "1", "true", "null", "\"0\"", "\"REGISTERED\"", "\"unknown\"" })
    void malformedColumnsCannotPassTheActualQueryDecoder(String value) throws Exception {
        var input = mapper.readTree("{\"columns\":[" + value + "]}");
        assertThatThrownBy(() -> decode(input)).isInstanceOfSatisfying(
            DashboardFailure.class,
            failure -> assertThat(failure.code()).isEqualTo(DashboardFailureCode.VALIDATION_ERROR)
        );
    }

    @Test
    void defaultsAndIndependentColumnCardinalityRemainUnchanged() {
        assertThat(decode(null).rows()).isEqualTo(20);
        assertThat(decode(mapper.createObjectNode()).offset()).isZero();
        assertThat(decode(null).columns()).isEmpty();
        var query = mapper.createObjectNode();
        var columns = query.putArray("columns");
        for (int i = 0; i < 8; i++) {
            columns.add("risk");
        }
        assertThat(decode(query).columns()).hasSize(8);
        columns.add("risk");
        assertThatThrownBy(() -> decode(query)).isInstanceOf(DashboardFailure.class);
    }

    @ParameterizedTest
    @CsvSource({
        "rows,-1",
        "rows,51",
        "offset,-1",
        "offset,1000001",
        "cadenceSeconds,0",
        "cadenceSeconds,86401",
    })
    void admissionStillRejectsValuesOutsideExistingBounds(String field, long value) {
        assertThatThrownBy(() ->
            decode(mapper.createObjectNode().put(field, value))
        ).isInstanceOfSatisfying(DashboardFailure.class, failure ->
            assertThat(failure.code()).isEqualTo(DashboardFailureCode.LIMIT_EXCEEDED)
        );
    }

    @Test
    void validEdgesAndOpenMetricKeysRemainSupported() {
        var lower = decode(
            mapper.createObjectNode().put("rows", 1).put("offset", 0).put("cadenceSeconds", 1)
        );
        assertThat(lower.rows()).isEqualTo(1);
        var upper = decode(
            mapper
                .createObjectNode()
                .put("rows", 50)
                .put("offset", 1000000)
                .put("cadenceSeconds", 86400)
        );
        assertThat(upper.cadenceSeconds()).isEqualTo(86400);
        String key = "a" + "x".repeat(99);
        assertThat(decode(mapper.createObjectNode().put("metric", key)).metric()).isEqualTo(key);
        for (String invalid : List.of(key + "x", "9metric", "field-with-hyphens")) {
            assertThatThrownBy(() ->
                decode(mapper.createObjectNode().put("metric", invalid))
            ).isInstanceOf(DashboardFailure.class);
        }
    }
}

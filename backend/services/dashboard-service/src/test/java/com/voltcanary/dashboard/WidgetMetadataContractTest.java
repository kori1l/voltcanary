package com.voltcanary.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.dashboard.contract.QueryTypes;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.query.QueryTimeResolver;
import com.voltcanary.dashboard.query.WidgetManifests;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class WidgetMetadataContractTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @ParameterizedTest
    @CsvSource({
        "configured-records,CONFIGURED_RECORDS,LIVE",
        "rule-window-result,RULE_WINDOW_RESULT,WINDOW",
        "vehicle-map,POSITIONS,SNAPSHOT_AND_INTERVAL",
        "vehicle-value,POSITIONS,SNAPSHOT",
        "vehicle-timeline,POSITIONS,SNAPSHOT_AND_INTERVAL",
        "fleet-count,COUNT,SNAPSHOT",
        "quality-and-freshness,QUALITY,SNAPSHOT_AND_INTERVAL",
        "location-matrix,MATRIX,COLUMN_TIME_BASIS",
        "context-note,NOTE,NONE",
        "maintenance-agenda,MAINTENANCE,EXPLICIT_INTERVAL",
        "incident-list,INCIDENTS,SNAPSHOT_OR_CREATED_INTERVAL",
        "energy-period,ENERGY,INTERVAL",
        "estimated-cost,COST,INTERVAL",
        "uptime-or-cycle,OPERATIONS,CONFIRMED_INTERVAL",
    })
    void manifestMetadataRetainsItsIndependentJsonVocabulary(
        String type,
        String result,
        String basis
    ) {
        var manifest = new WidgetManifests().find(type, 1).orElseThrow();
        var wire = mapper.valueToTree(manifest);
        assertThat(wire.path("resultType").asText()).isEqualTo(result);
        assertThat(wire.path("timeBasis").asText()).isEqualTo(basis);
        assertThat(manifest.maxRows()).isEqualTo(50);
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "1", "true", "\"0\"", "\"UNKNOWN\"" })
    void malformedMetadataDoesNotBecomeTypedDomainState(String value) {
        for (String field : new String[] { "resultType", "timeBasis" }) {
            assertThatThrownBy(() ->
                mapper.readValue("{\"" + field + "\":" + value + "}", QueryTypes.Manifest.class)
            ).isInstanceOf(com.fasterxml.jackson.databind.JsonMappingException.class);
        }
        assertThatThrownBy(() ->
            mapper.readValue("{\"comparisonBasis\":" + value + "}", QueryTypes.Frame.class)
        ).isInstanceOf(com.fasterxml.jackson.databind.JsonMappingException.class);
    }

    @Test
    void comparisonProvenanceKeepsIntervalsAndDefaultTimezone() {
        var resolver = new QueryTimeResolver();
        var asOf = Instant.parse("2026-10-15T12:00:00Z");
        var current = resolver.resolve(null, null, null, asOf);
        assertThat(current.from()).isEqualTo(Instant.parse("2026-10-14T12:00:00Z"));
        assertThat(current.timezone()).isEqualTo("UTC");
        assertThat(mapper.valueToTree(current).path("comparisonBasis").asText()).isEqualTo("NONE");
        var previous = resolver.resolve(
            null,
            null,
            new QueryTypes.Compare(QueryTypes.CompareMode.PREVIOUS, null, null),
            asOf
        );
        assertThat(previous.compareFrom()).isEqualTo(Instant.parse("2026-10-13T12:00:00Z"));
        assertThat(previous.compareTo()).isEqualTo(current.from());
        assertThat(mapper.valueToTree(previous).path("comparisonBasis").asText()).isEqualTo(
            "PREVIOUS_EQUAL_DURATION"
        );
        var manual = resolver.resolve(
            null,
            null,
            new QueryTypes.Compare(
                QueryTypes.CompareMode.MANUAL,
                Instant.parse("2026-09-01T00:00:00Z"),
                Instant.parse("2026-09-02T00:00:00Z")
            ),
            asOf
        );
        assertThat(mapper.valueToTree(manual).path("comparisonBasis").asText()).isEqualTo(
            "MANUAL_EXPLICIT_INTERVAL"
        );
        var month = resolver.resolve(
            new QueryTypes.Time(
                QueryTypes.TimeMode.CALENDAR,
                QueryTypes.Preset.MONTH_TO_DATE,
                "UTC",
                null,
                null
            ),
            null,
            null,
            asOf
        );
        assertThat(month.from()).isEqualTo(Instant.parse("2026-10-01T00:00:00Z"));
        var maximum = new QueryTypes.Time(
            QueryTypes.TimeMode.FIXED,
            null,
            "UTC",
            Instant.parse("2026-09-14T12:00:00Z"),
            asOf
        );
        assertThat(resolver.resolve(maximum, null, null, asOf).to()).isEqualTo(asOf);
        var oversized = new QueryTypes.Time(
            QueryTypes.TimeMode.FIXED,
            null,
            "UTC",
            Instant.parse("2026-09-13T12:00:00Z"),
            asOf
        );
        assertThatThrownBy(() -> resolver.resolve(oversized, null, null, asOf)).isInstanceOf(
            DashboardFailure.class
        );
    }
}

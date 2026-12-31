package com.voltcanary.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.voltcanary.common.business.dashboard.DashboardCadenceSource;
import com.voltcanary.common.business.dashboard.DashboardFreshnessPolicy;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.dashboard.contract.QueryTypes;
import com.voltcanary.dashboard.domain.DashboardDefinition.Widget;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.EvidenceOwner;
import com.voltcanary.dashboard.port.DashboardEvidenceReads;
import com.voltcanary.dashboard.query.QueryTimeResolver;
import com.voltcanary.dashboard.query.WidgetEvidenceProjection;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WidgetEvidenceProjectionTest {

    @Test
    void widgetOverridesAffectAgeWithoutRewritingOwnerProvenance() throws Exception {
        var override = mapper.readValue(
            "{\"freshnessPolicy\":\"PERIODIC\",\"cadenceSeconds\":20}",
            QueryTypes.Config.class
        );
        var telemetry = source();
        telemetry
            .putArray("latest")
            .addObject()
            .put("deviceId", device.toString())
            .put("measuredAt", asOf.toString());
        var result = projection.project(
            widget("fleet-count"),
            override,
            frame,
            scope,
            Map.of(EvidenceOwner.TELEMETRY, telemetry)
        );
        assertThat(result.at("/freshness/0/state").asText()).isEqualTo("fresh");
        assertThat(result.at("/freshness/0/thresholdSeconds").asLong()).isEqualTo(60);
        assertThat(result.at("/freshness/0/cadenceBasis").asText()).isEqualTo(
            "CONFIGURED_SOURCE_OR_WIDGET"
        );
        assertThat(result.at("/devices/0/sourcePolicy").asText()).isEqualTo("MANUAL");
        assertThat(result.at("/devices/0/cadenceSource").asText()).isEqualTo("dashboard_default");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource(
        value = {
            "PERIODIC,OFFLINE,NULL,300,fresh,300,0",
            "PERIODIC,OFFLINE,NULL,301,stale,300,0",
            "PERIODIC,ACTIVE,20,60,fresh,60,1",
            "PERIODIC,ACTIVE,20,61,stale,60,1",
            "PERIODIC,ACTIVE,120,360,fresh,360,1",
            "PERIODIC,DISABLED,120,361,stale,360,0",
            "MANUAL,ACTIVE,60,NULL,manual_import,180,1",
            "SPARSE,ACTIVE,60,NULL,sparse,180,1",
            "PERIODIC,ACTIVE,60,NULL,unknown,180,1",
            "NULL,ACTIVE,60,180,fresh,180,1",
        },
        nullValues = "NULL"
    )
    void measurementAgeKeepsThresholdEdgesAndRegistrationIndependent(
        DashboardFreshnessPolicy policy,
        DeviceStatus registration,
        Long cadence,
        Long ageSeconds,
        String expectedState,
        long expectedThreshold,
        long expectedActive
    ) {
        var selected = new DashboardEvidenceReads.Device(
            device,
            "Fixture",
            "SENSOR",
            null,
            registration,
            cadence,
            cadence == null
                ? DashboardCadenceSource.DASHBOARD_DEFAULT
                : DashboardCadenceSource.SOURCE_CONFIGURATION,
            policy,
            asOf
        );
        var snapshot = new DashboardEvidenceReads.ScopeSnapshot(
            scope.userId(),
            scope.accountId(),
            1,
            1,
            0,
            List.of(selected),
            List.of(),
            false,
            asOf
        );
        var telemetry = source();
        var latest = telemetry.putArray("latest");
        if (ageSeconds != null) latest
            .addObject()
            .put("deviceId", device.toString())
            .put("measuredAt", asOf.minusSeconds(ageSeconds).toString());
        var result = projection.project(
            widget("fleet-count"),
            config,
            frame,
            snapshot,
            Map.of(EvidenceOwner.TELEMETRY, telemetry)
        );
        var row = result.path("freshness").get(0);
        assertThat(row.path("state").asText()).isEqualTo(expectedState);
        assertThat(row.path("thresholdSeconds").asLong()).isEqualTo(expectedThreshold);
        assertThat(row.path("cadenceBasis").asText()).isEqualTo(
            cadence == null ? "DASHBOARD_DEFAULT" : "CONFIGURED_SOURCE_OR_WIDGET"
        );
        assertThat(row.path("meaning").asText()).isEqualTo("MEASUREMENT_AGE_NOT_CONNECTIVITY");
        assertThat(result.at("/counts/registrationActive").asLong()).isEqualTo(expectedActive);
        assertThat(result.at("/counts/registered").asLong()).isEqualTo(1);
    }

    private final ObjectMapper mapper = JsonMapper.builder()
        .addModule(new JavaTimeModule())
        .build();
    private final WidgetEvidenceProjection projection = new WidgetEvidenceProjection(
        mapper,
        new com.voltcanary.dashboard.query.WidgetQueryDecoder(mapper)
    );
    private final UUID device = UUID.randomUUID();
    private final Instant asOf = Instant.parse("2026-10-09T00:00:00Z");
    private final DashboardEvidenceReads.ScopeSnapshot scope =
        new DashboardEvidenceReads.ScopeSnapshot(
            UUID.randomUUID(),
            UUID.randomUUID(),
            1,
            1,
            0,
            List.of(
                new DashboardEvidenceReads.Device(
                    device,
                    "Fixture",
                    "SENSOR",
                    null,
                    DeviceStatus.ACTIVE,
                    null,
                    DashboardCadenceSource.DASHBOARD_DEFAULT,
                    DashboardFreshnessPolicy.MANUAL,
                    asOf
                )
            ),
            List.of(),
            false,
            asOf
        );
    private final QueryTypes.Frame frame = new QueryTimeResolver().resolve(
        QueryTypes.Time.defaultTime(),
        null,
        null,
        asOf
    );
    private final QueryTypes.Config config = new QueryTypes.Config(
        "activePowerW",
        "W",
        QueryTypes.Reducer.MEAN,
        null,
        null,
        20,
        0,
        null,
        null,
        null,
        List.of(),
        List.of()
    );

    private Widget widget(String type) {
        return new Widget("fixture", type, 1, "Fixture", null, null, null, null, null);
    }

    private com.fasterxml.jackson.databind.node.ObjectNode source() {
        var result = mapper
            .createObjectNode()
            .put("evaluatedCount", 1)
            .put("deniedBindingCount", 0);
        result.putArray("authorizedDeviceIds").add(device.toString());
        result
            .putArray("registeredMetrics")
            .addObject()
            .put("key", "activePowerW")
            .put("unit", "W");
        return result;
    }

    @Test
    void energyKeepsCoverageAndUndefinedZeroBaselinePercentage() {
        var energy = source();
        energy
            .putObject("period")
            .put("energyKWh", 0.5)
            .put("coverage", "PARTIAL")
            .put("coverageFraction", 0.5)
            .put("estimate", false);
        energy
            .putObject("baseline")
            .put("energyKWh", 0)
            .put("coverage", "COMPLETE")
            .put("coverageFraction", 1);
        var result = projection.project(
            widget("energy-period"),
            config,
            frame,
            scope,
            Map.of(EvidenceOwner.ENERGY, energy)
        );
        assertThat(result.path("energy").path("coverage").asText()).isEqualTo("PARTIAL");
        assertThat(result.path("comparison").path("difference").asDouble()).isEqualTo(0.5);
        assertThat(result.path("comparison").path("percent").isNull()).isTrue();
        assertThat(result.path("comparison").path("reason").asText()).isEqualTo("zero_baseline");
        assertThat(result.path("peakMeaning").asText()).contains("NOT_SIMULTANEOUS_FLEET_PEAK");
    }

    @Test
    void taskRiskShowsHighAndMissingRecordsWithoutInventingScores() {
        var riskWidget = new Widget(
            "risk",
            "risk-list",
            1,
            "Risk",
            null,
            null,
            mapper.createObjectNode().put("riskFilter", "HIGH_OR_UNKNOWN"),
            null,
            null
        );
        var source = source();
        source.putArray("risks");
        var unknown = projection.project(
            riskWidget,
            config,
            frame,
            scope,
            Map.of(EvidenceOwner.ANALYTICS, source)
        );
        assertThat(unknown.path("rows").get(0).path("level").asText()).isEqualTo("UNKNOWN");
        assertThat(unknown.path("rows").get(0).path("score").isNull()).isTrue();
        source
            .withArray("risks")
            .addObject()
            .put("deviceId", device.toString())
            .put("level", "LOW")
            .put("score", 0.1);
        assertThat(
            projection
                .project(riskWidget, config, frame, scope, Map.of(EvidenceOwner.ANALYTICS, source))
                .path("total")
                .asInt()
        ).isZero();
        ((com.fasterxml.jackson.databind.node.ObjectNode) source.path("risks").get(0))
            .put("level", "HIGH")
            .put("score", 0.8);
        assertThat(
            projection
                .project(riskWidget, config, frame, scope, Map.of(EvidenceOwner.ANALYTICS, source))
                .path("total")
                .asInt()
        ).isEqualTo(1);
    }

    @Test
    void zeroSummaryBaselineAndManualAgeStayExplicit() {
        var source = source();
        source
            .putArray("summaries")
            .addObject()
            .put("metric", "activePowerW")
            .put("unit", "W")
            .put("mean", 0)
            .put("sampleCount", 500)
            .put("deviceCount", 1);
        source
            .putArray("baselineSummaries")
            .addObject()
            .put("metric", "activePowerW")
            .put("unit", "W")
            .put("mean", 0);
        var summary = projection.project(
            widget("metric-summary"),
            config,
            frame,
            scope,
            Map.of(EvidenceOwner.TELEMETRY, source)
        );
        assertThat(summary.path("resultType").asText()).isEqualTo("SUMMARY");
        assertThat(summary.path("comparison").path("difference").asDouble()).isZero();
        assertThat(summary.path("comparison").path("percent").isNull()).isTrue();
        assertThat(summary.path("comparison").path("reason").asText()).isEqualTo("zero_baseline");
        var fleet = projection.project(
            widget("fleet-count"),
            config,
            frame,
            scope,
            Map.of(EvidenceOwner.TELEMETRY, source)
        );
        assertThat(fleet.path("counts").path("manualImport").asInt()).isEqualTo(1);
        assertThat(fleet.path("counts").path("fresh").asInt()).isZero();
    }

    @Test
    void recordedTrainedConfidenceIsNotAccuracyAndUnavailablePredictionHasNone() {
        var source = source();
        source
            .putArray("predictions")
            .addObject()
            .put("deviceId", device.toString())
            .put("predictionStatus", "TRAINED_MODEL")
            .put("confidence", 0.8);
        var result = projection.project(
            widget("prediction-evidence"),
            config,
            frame,
            scope,
            Map.of(EvidenceOwner.ANALYTICS, source)
        );
        assertThat(result.path("rows").get(0).path("confidence").asDouble()).isEqualTo(0.8);
        ((com.fasterxml.jackson.databind.node.ObjectNode) source.path("predictions").get(0)).put(
            "predictionStatus",
            "UNAVAILABLE"
        );
        result = projection.project(
            widget("prediction-evidence"),
            config,
            frame,
            scope,
            Map.of(EvidenceOwner.ANALYTICS, source)
        );
        assertThat(result.path("rows").get(0).path("confidence").isNull()).isTrue();
    }

    @Test
    void forgedOwnerIdsAndWrongCanonicalUnitCannotBecomeData() {
        var source = source();
        source.putArray("authorizedDeviceIds").add(UUID.randomUUID().toString());
        var forged = source;
        assertThatThrownBy(() ->
            projection.project(
                widget("fleet-count"),
                config,
                frame,
                scope,
                Map.of(EvidenceOwner.TELEMETRY, forged)
            )
        ).isInstanceOf(DashboardFailure.class);
        source = source();
        source
            .withArray("registeredMetrics")
            .removeAll()
            .addObject()
            .put("key", "activePowerW")
            .put("unit", "V");
        var wrongUnit = source;
        assertThatThrownBy(() -> projection.registered(config, wrongUnit)).isInstanceOf(
            DashboardFailure.class
        );
    }
}

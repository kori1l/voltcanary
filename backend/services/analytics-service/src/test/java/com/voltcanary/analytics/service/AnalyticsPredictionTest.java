package com.voltcanary.analytics.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.analytics.baseline.BaselineStats;
import com.voltcanary.analytics.domain.MaintenanceMlBehavior;
import com.voltcanary.analytics.domain.MaintenanceWindowReadModel;
import com.voltcanary.analytics.domain.MlDeploymentMode;
import com.voltcanary.analytics.domain.MlDeploymentScope;
import com.voltcanary.analytics.domain.MlInferenceRiskLevel;
import com.voltcanary.analytics.domain.MlInferenceStatus;
import com.voltcanary.analytics.domain.MlModelFamily;
import com.voltcanary.analytics.domain.MlModelOrigin;
import com.voltcanary.analytics.domain.MlModelStatus;
import com.voltcanary.analytics.domain.MlRuntimeModelType;
import com.voltcanary.analytics.domain.PredictionAvailability;
import com.voltcanary.analytics.domain.PredictionFallbackReason;
import com.voltcanary.analytics.domain.PredictionMode;
import com.voltcanary.analytics.domain.PredictionStatus;
import com.voltcanary.analytics.domain.RiskScore;
import com.voltcanary.analytics.dto.MlModelVersionDto;
import com.voltcanary.analytics.dto.MlResolvedDeploymentPolicyResponse;
import com.voltcanary.analytics.dto.MlSettingsResponse;
import com.voltcanary.analytics.ml.MlClient;
import com.voltcanary.analytics.ml.MlInferenceModelPreference;
import com.voltcanary.analytics.ml.MlInferenceResponse;
import com.voltcanary.analytics.telemetry.TelemetryChartResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AnalyticsPredictionTest {

    private static final Instant NOW = Instant.parse("2026-05-29T10:00:00Z");
    private static final UUID DEVICE = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID MODEL = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final UUID WINDOW = UUID.fromString("00000000-0000-0000-0000-000000000004");
    private static final String METRIC = "activePowerW";
    private static final String DEVICE_TYPE = "FRIDGE";
    private static final double CONFIDENCE = 0.8;
    private static final double CONFIDENCE_FACTOR = 0.5;

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final MlClient client = mock(MlClient.class);
    private final MlModelRegistryService registry = mock(MlModelRegistryService.class);
    private final AnalyticsPredictionTraceService trace = new AnalyticsPredictionTraceService(
        mapper
    );
    private final AnalyticsMlRuntimeDecisionService decisions =
        new AnalyticsMlRuntimeDecisionService(mapper);
    private final AnalyticsPrediction prediction = new AnalyticsPrediction(
        client,
        new PredictionModelSelection(registry, decisions),
        trace,
        new AnalyticsBaselineFeatureService(trace)
    );

    private MlSettingsResponse settings = settings(
        PredictionMode.MODEL_OR_BASELINE_HEURISTIC,
        MaintenanceMlBehavior.REDUCE_CONFIDENCE
    );
    private MlResolvedDeploymentPolicyResponse policy = policy(MlDeploymentMode.ACTIVE, 100, false);
    private List<MaintenanceWindowReadModel> windows = List.of();
    private List<String> deviceTypes = List.of(DEVICE_TYPE);

    @Test
    void sendsThePinnedModelAndDescribesItsAnswer() throws Exception {
        var prepared = prepare(response());
        var preference = ArgumentCaptor.forClass(MlInferenceModelPreference.class);
        verify(client).requestPrediction(
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            preference.capture()
        );
        assertThat(preference.getValue().modelVersionId()).isEqualTo(MODEL.toString());
        assertThat(preference.getValue().requiredFeatureSchemaHash()).isEqualTo("schema");
        assertThat(preference.getValue().requiredHorizonDays()).isEqualTo(7);
        assertThat(preference.getValue().modelVersion()).isEqualTo("3");
        assertThat(preference.getValue().artifactUri()).isEqualTo("s3://model");
        assertThat(preference.getValue().manifestUri()).isEmpty();
        assertThat(prepared.all()).containsExactly(prepared.primary());
        var payload = payload(prepared);
        assertAvailability(
            payload,
            PredictionAvailability.AVAILABLE,
            PredictionFallbackReason.NONE
        );
        assertThat(payload.path("confidence").asDouble()).isEqualTo(CONFIDENCE);
        assertThat(payload.path("inputHash").asText()).isEqualTo("answer-hash");
        assertThat(payload.path("reason").asText()).isEmpty();
    }

    @Test
    void keepsTheShadowAnswerNextToTheFallback() throws Exception {
        policy = policy(MlDeploymentMode.SHADOW, 100, true);
        var prepared = prepare(response());
        assertThat(prepared.all()).hasSize(2).last().isSameAs(prepared.primary());
        assertThat(prepared.all().getFirst().getStatus()).isEqualTo(PredictionStatus.SHADOW);
        assertThat(prepared.all().getFirst().getInputHash()).isEqualTo("input-hash");
        assertAvailability(
            payload(prepared),
            PredictionAvailability.UNAVAILABLE,
            PredictionFallbackReason.ML_UNAVAILABLE_OR_BASELINE_FALLBACK
        );
        policy = policy(MlDeploymentMode.SHADOW, 100, false);
        assertAvailability(
            payload(prepare(response())),
            PredictionAvailability.AVAILABLE,
            PredictionFallbackReason.NONE
        );
    }

    @Test
    void doesNotAskTheModelWhenItMayNotAnswer() throws Exception {
        policy = policy(MlDeploymentMode.CANARY, 0, true);
        assertAvailability(
            payload(prepare(response())),
            PredictionAvailability.CANARY_NOT_INCLUDED,
            PredictionFallbackReason.CANARY_NOT_INCLUDED
        );
        policy = policy(MlDeploymentMode.ACTIVE, 100, true);
        deviceTypes = List.of("BOILER");
        assertAvailability(
            payload(prepare(response())),
            PredictionAvailability.INCOMPATIBLE_MODEL,
            PredictionFallbackReason.INCOMPATIBLE_DEVICE_TYPE
        );
        settings = settings(PredictionMode.RULE_BASED_ONLY, MaintenanceMlBehavior.SUPPRESS_ML);
        var disabled = payload(prepare(response()));
        assertAvailability(
            disabled,
            PredictionAvailability.DISABLED,
            PredictionFallbackReason.ML_DISABLED
        );
        assertThat(disabled.path("reason").asText()).isEqualTo("disabled");
        verify(client, never()).requestPrediction(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void maintenanceReducesTheConfidenceOrSuppressesTheModel() throws Exception {
        windows = List.of(window());
        assertThat(payload(prepare(response())).path("confidence").asDouble()).isEqualTo(
            CONFIDENCE * CONFIDENCE_FACTOR
        );
        settings = settings(PredictionMode.MODEL_ONLY, MaintenanceMlBehavior.SUPPRESS_ML);
        var suppressed = payload(prepare(response()));
        assertAvailability(
            suppressed,
            PredictionAvailability.SUPPRESSED_MAINTENANCE,
            PredictionFallbackReason.MAINTENANCE_SUPPRESSED
        );
        assertThat(suppressed.path("reason").asText()).isEqualTo("maintenance");
        assertThat(suppressed.path("confidence").asDouble()).isZero();
    }

    @Test
    void anUnreachableModelIsUnavailable() throws Exception {
        var payload = payload(prepare(null));
        assertAvailability(
            payload,
            PredictionAvailability.UNAVAILABLE,
            PredictionFallbackReason.ML_UNAVAILABLE_OR_BASELINE_FALLBACK
        );
        assertThat(payload.path("inputHash").asText()).isEqualTo("input-hash");
    }

    private AnalyticsPrediction.PreparedPrediction prepare(MlInferenceResponse answer) {
        when(registry.getModel(ACCOUNT, MODEL)).thenReturn(model());
        when(client.requestPrediction(any(), any(), any(), any(), any(), any(), any())).thenReturn(
            answer
        );
        var chart = new TelemetryChartResponse(
            DEVICE,
            METRIC,
            List.of(new TelemetryChartResponse.Point(NOW.minusSeconds(60), 120))
        );
        var risk = new RiskScore();
        risk.setScore(40);
        return prediction.prepare(
            new AnalyticsInputReader.Input(
                DEVICE,
                NOW,
                NOW.minusSeconds(3600),
                NOW,
                "1h",
                List.of(METRIC),
                new AnalyticsResourceContext.Context(
                    windows,
                    DEVICE_TYPE,
                    ACCOUNT,
                    settings,
                    policy
                ),
                List.of(chart),
                Map.of(METRIC, chart),
                List.of(),
                0,
                "input-hash"
            ),
            new AnalyticsComputation.Computed(
                List.of(),
                List.of(),
                List.of(),
                risk,
                new BaselineStats(100, 101, 130, 80, 140, 12),
                chart,
                List.of(),
                false
            )
        );
    }

    private JsonNode payload(AnalyticsPrediction.PreparedPrediction prepared) throws Exception {
        return mapper.readTree(prepared.primary().getPredictionJson());
    }

    private static void assertAvailability(
        JsonNode payload,
        PredictionAvailability availability,
        PredictionFallbackReason reason
    ) {
        assertThat(payload.path("availabilityStatus").asText()).isEqualTo(availability.name());
        assertThat(payload.path("fallbackReason").asText()).isEqualTo(reason.wireValue());
    }

    private static MlSettingsResponse settings(
        PredictionMode mode,
        MaintenanceMlBehavior maintenance
    ) {
        return new MlSettingsResponse(
            ACCOUNT,
            DEVICE,
            true,
            mode,
            CONFIDENCE_FACTOR,
            maintenance,
            true,
            "ACCOUNT",
            NOW
        );
    }

    private static MlResolvedDeploymentPolicyResponse policy(
        MlDeploymentMode mode,
        int canaryPercent,
        boolean fallback
    ) {
        return new MlResolvedDeploymentPolicyResponse(
            MlDeploymentScope.ACCOUNT,
            null,
            MODEL,
            mode,
            DEVICE_TYPE,
            canaryPercent,
            null,
            fallback,
            null
        );
    }

    private static MaintenanceWindowReadModel window() {
        var window = new MaintenanceWindowReadModel();
        window.setMaintenanceWindowId(WINDOW);
        window.setDeviceId(DEVICE);
        window.setStartAt(NOW.minusSeconds(600));
        window.setEndAt(NOW);
        window.setExcludeFromMl(true);
        return window;
    }

    private MlModelVersionDto model() {
        return new MlModelVersionDto(
            MODEL,
            ACCOUNT,
            "key",
            3,
            MlModelFamily.ANOMALY_DETECTION,
            "isolation",
            MlModelStatus.ACTIVE,
            null,
            null,
            "schema",
            "s3://model",
            null,
            "hash",
            null,
            deviceTypes,
            List.of(METRIC),
            Map.of("featureSnapshotHorizonDays", "7", "featureSetVersion", "v2"),
            MlModelOrigin.TRAINED,
            false,
            false,
            null,
            null,
            NOW,
            null
        );
    }

    private static MlInferenceResponse response() {
        return new MlInferenceResponse(
            DEVICE,
            MODEL.toString(),
            "model",
            "3",
            MlRuntimeModelType.TRAINED_TABULAR_ANOMALY,
            "READY",
            MlInferenceStatus.TRAINED_MODEL,
            0.4,
            0.3,
            MlInferenceRiskLevel.values()[0],
            CONFIDENCE,
            List.of(),
            List.of(),
            List.of(),
            "answer-hash"
        );
    }
}

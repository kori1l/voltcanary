package com.voltcanary.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.voltcanary.analytics.domain.AnalyticsFailure;
import com.voltcanary.analytics.domain.AnalyticsJobStatus;
import com.voltcanary.analytics.domain.FailureRiskBand;
import com.voltcanary.analytics.domain.FailureRiskDriver;
import com.voltcanary.analytics.domain.FindingStatus;
import com.voltcanary.analytics.domain.MaintenanceMlBehavior;
import com.voltcanary.analytics.domain.MlDeploymentMode;
import com.voltcanary.analytics.domain.MlDeploymentPolicy;
import com.voltcanary.analytics.domain.MlDeploymentScope;
import com.voltcanary.analytics.domain.MlInferenceRiskLevel;
import com.voltcanary.analytics.domain.MlInferenceStatus;
import com.voltcanary.analytics.domain.MlModelFamily;
import com.voltcanary.analytics.domain.MlModelStatus;
import com.voltcanary.analytics.domain.MlModelVersion;
import com.voltcanary.analytics.domain.MlRuntimeModelType;
import com.voltcanary.analytics.domain.PredictionFallbackReason;
import com.voltcanary.analytics.domain.PredictionMode;
import com.voltcanary.analytics.domain.PredictionStatus;
import com.voltcanary.analytics.domain.RiskDriverDirection;
import com.voltcanary.analytics.dto.AnomalyResponse;
import com.voltcanary.analytics.dto.BaselineResponse;
import com.voltcanary.analytics.dto.FeatureSetResponse;
import com.voltcanary.analytics.dto.MlSettingsRequest;
import com.voltcanary.analytics.dto.PredictionResponse;
import com.voltcanary.analytics.dto.RecalculateResponse;
import com.voltcanary.analytics.dto.RecommendationResponse;
import com.voltcanary.analytics.dto.RiskResponse;
import com.voltcanary.analytics.ml.MlClient;
import com.voltcanary.analytics.ml.MlExcludedInterval;
import com.voltcanary.analytics.ml.MlInferenceBaseline;
import com.voltcanary.analytics.ml.MlInferenceModelPreference;
import com.voltcanary.analytics.ml.MlInferenceRecentWindow;
import com.voltcanary.analytics.ml.MlInferenceResponse;
import com.voltcanary.analytics.repository.AnalyticsJobRepository;
import com.voltcanary.analytics.repository.AnomalyRepository;
import com.voltcanary.analytics.repository.DeviceBaselineRepository;
import com.voltcanary.analytics.repository.MlDeploymentPolicyRepository;
import com.voltcanary.analytics.repository.MlModelVersionRepository;
import com.voltcanary.analytics.repository.PredictionResultRepository;
import com.voltcanary.analytics.repository.RecommendationRepository;
import com.voltcanary.analytics.service.AnalyticsJobService;
import com.voltcanary.analytics.service.DeviceMetadataClient;
import com.voltcanary.analytics.service.MaintenanceWindowProjectionService;
import com.voltcanary.analytics.telemetry.TelemetryChartResponse;
import com.voltcanary.analytics.telemetry.TelemetryClient;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.device.MaintenanceWindowChangedEvent;
import com.voltcanary.common.events.device.MaintenanceWindowEventType;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@AutoConfigureTestRestTemplate
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "app.kafka.consume-enabled=false",
        "app.kafka.publish-enabled=false",
        "app.analytics.authorization.enabled=false",
        "app.analytics.jobs.async=false",
        "spring.datasource.url=jdbc:h2:mem:analytics-recalculation;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=false",
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=true",
    }
)
class AnalyticsRecalculationTest extends SignedUserTest {

    @org.junit.jupiter.api.BeforeEach
    void authenticateUserReads() {
        TelemetryClientStubs.answerBatches(telemetryClient);
        when(telemetryClient.metrics(any(), any(), any())).thenReturn(
            List.of(
                new com.voltcanary.analytics.telemetry.TelemetryMetricResponse(
                    "activePowerW",
                    "W",
                    "number",
                    0,
                    10000,
                    "Power"
                )
            )
        );
        when(alertRuleClient.effectiveRules(any(), any())).thenReturn(List.of());
        restTemplate.getRestTemplate().setInterceptors(
            java.util.List.of((request, body, execution) -> {
                if (
                    request.getURI().getPath().startsWith("/analytics/") &&
                    !request.getHeaders().containsHeader("Authorization")
                ) {
                    request
                        .getHeaders()
                        .setBearerAuth(
                            com.voltcanary.common.test.SignedUserTokens.create(
                                java.util.UUID.fromString("11111111-1111-1111-1111-111111111111"),
                                "actor@example.invalid",
                                "USER"
                            )
                        );
                }
                return execution.execute(request, body);
            })
        );
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @MockitoBean
    private TelemetryClient telemetryClient;

    @MockitoBean
    private MlClient mlClient;

    @MockitoBean
    private DeviceMetadataClient deviceMetadataClient;

    @MockitoBean
    private com.voltcanary.analytics.service.AlertRuleClient alertRuleClient;

    @Test
    void unavailableRulesFailTheJobWithoutReplacingTheLastSuccessfulResults() {
        UUID device = UUID.randomUUID();
        Instant start = Instant.parse("2026-05-13T00:00:00Z");
        var points = java.util.stream.IntStream.range(0, 12)
            .mapToObj(index -> point(start.plusSeconds(index * 60L), 100 + index))
            .toList();
        when(telemetryClient.readings(eq(device), eq("activePowerW"), any(), any())).thenReturn(
            new TelemetryChartResponse(device, "activePowerW", points)
        );
        org.mockito.Mockito.doAnswer(call -> {
            assertThat(
                org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()
            ).isFalse();
            return List.of();
        })
            .when(alertRuleClient)
            .effectiveRules(eq(device), any());
        assertThat(jobService.enqueueRecalculation(device).status()).isEqualTo(
            AnalyticsJobStatus.COMPLETED
        );
        UUID baseline = baselineRepository
            .findFirstByDeviceIdOrderByCalculatedAtDesc(device)
            .orElseThrow()
            .getId();
        when(alertRuleClient.effectiveRules(eq(device), any())).thenThrow(
            new ApplicationFailure(
                AnalyticsFailure.ALERT_RULES_UNAVAILABLE,
                "Rule snapshot unavailable"
            )
        );
        assertThat(jobService.enqueueRecalculation(device).status()).isEqualTo(
            AnalyticsJobStatus.FAILED
        );
        assertThat(
            baselineRepository
                .findFirstByDeviceIdOrderByCalculatedAtDesc(device)
                .orElseThrow()
                .getId()
        ).isEqualTo(baseline);
    }

    @Autowired
    private DeviceBaselineRepository baselineRepository;

    @Autowired
    private AnomalyRepository anomalyRepository;

    @Autowired
    private RecommendationRepository recommendationRepository;

    @Autowired
    private PredictionResultRepository predictionResultRepository;

    @Autowired
    private MlModelVersionRepository modelVersionRepository;

    @Autowired
    private MlDeploymentPolicyRepository deploymentPolicyRepository;

    @Autowired
    private AnalyticsJobService jobService;

    @Autowired
    private AnalyticsJobRepository jobRepository;

    @Autowired
    private MaintenanceWindowProjectionService maintenanceWindowProjectionService;

    @Test
    void repeatedTelemetryWindowUpdatesDeterministicResultsWithoutDuplicateEvents() {
        UUID device = UUID.randomUUID();
        Instant start = Instant.parse("2026-05-13T00:00:00Z");
        var points = java.util.stream.IntStream.range(0, 10)
            .mapToObj(index -> point(start.plusSeconds(index * 60L), index == 9 ? 400 : 100))
            .toList();
        when(telemetryClient.readings(eq(device), eq("activePowerW"), any(), any())).thenReturn(
            new TelemetryChartResponse(device, "activePowerW", points)
        );
        Instant eventTime = start.plusSeconds(600);
        assertThat(jobService.enqueueRecalculation(device, eventTime).status()).isEqualTo(
            AnalyticsJobStatus.COMPLETED
        );
        var originalAnomalies = anomalyRepository.findTop100ByDeviceIdOrderByDetectedAtDesc(device);
        assertThat(originalAnomalies).isNotEmpty();
        var risk = riskRepository.findFirstByDeviceIdOrderByCalculatedAtDesc(device).orElseThrow();
        long eventCount = outboxRepository.count();

        assertThat(jobService.enqueueRecalculation(device, eventTime).status()).isEqualTo(
            AnalyticsJobStatus.COMPLETED
        );

        assertThat(anomalyRepository.findTop100ByDeviceIdOrderByDetectedAtDesc(device))
            .extracting(com.voltcanary.analytics.domain.Anomaly::getId)
            .containsExactlyInAnyOrderElementsOf(
                originalAnomalies
                    .stream()
                    .map(com.voltcanary.analytics.domain.Anomaly::getId)
                    .toList()
            );
        assertThat(
            anomalyRepository.findTop100ByDeviceIdAndStatusOrderByDetectedAtDesc(
                device,
                FindingStatus.ACTIVE
            )
        ).hasSize(originalAnomalies.size());
        assertThat(
            riskRepository.findFirstByDeviceIdOrderByCalculatedAtDesc(device).orElseThrow().getId()
        ).isEqualTo(risk.getId());
        assertThat(outboxRepository.count()).isEqualTo(eventCount);
    }

    @Autowired
    private com.voltcanary.analytics.repository.RiskScoreRepository riskRepository;

    @Autowired
    private com.voltcanary.analytics.repository.AnalyticsEventOutboxRepository outboxRepository;

    @Test
    void recalculateCreatesBaselineAnomaliesRiskAndRecommendations() {
        UUID deviceId = UUID.randomUUID();
        Instant start = Instant.parse("2026-05-13T00:00:00Z");
        List<TelemetryChartResponse.Point> points = List.of(
            point(start, 100),
            point(start.plusSeconds(60), 100),
            point(start.plusSeconds(120), 100),
            point(start.plusSeconds(180), 100),
            point(start.plusSeconds(240), 100),
            point(start.plusSeconds(300), 100),
            point(start.plusSeconds(360), 100),
            point(start.plusSeconds(420), 100),
            point(start.plusSeconds(480), 100),
            point(start.plusSeconds(540), 400)
        );
        List<TelemetryChartResponse.Point> nextPoints = List.of(
            point(start, 120),
            point(start.plusSeconds(60), 120),
            point(start.plusSeconds(120), 120),
            point(start.plusSeconds(180), 120),
            point(start.plusSeconds(240), 120),
            point(start.plusSeconds(300), 120),
            point(start.plusSeconds(360), 120),
            point(start.plusSeconds(420), 120),
            point(start.plusSeconds(480), 120),
            point(start.plusSeconds(540), 480)
        );
        when(
            telemetryClient.readings(
                eq(deviceId),
                eq("activePowerW"),
                any(Instant.class),
                any(Instant.class)
            )
        ).thenReturn(
            new TelemetryChartResponse(deviceId, "activePowerW", points),
            new TelemetryChartResponse(deviceId, "activePowerW", nextPoints)
        );
        when(
            mlClient.requestPrediction(
                eq(deviceId),
                any(Instant.class),
                any(),
                org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
                org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
                org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
                org.mockito.ArgumentMatchers.<MlInferenceModelPreference>any()
            )
        ).thenReturn(
            new MlInferenceResponse(
                deviceId,
                "voltcanary-baseline-heuristic",
                "baseline-heuristic-v1",
                MlRuntimeModelType.BASELINE_HEURISTIC,
                "READY_HEURISTIC",
                MlInferenceStatus.BASELINE_HEURISTIC,
                0.12,
                0.08,
                MlInferenceRiskLevel.LOW,
                0.5,
                List.of(Map.of("metric", "activePowerW", "score", 0.12, "severity", "LOW")),
                List.of("Mock inference result"),
                List.of("Continue normal monitoring."),
                "ml-input-hash"
            )
        );

        Instant requestStartedAt = Instant.now();
        ResponseEntity<RecalculateResponse> recalculated = restTemplate.postForEntity(
            "/analytics/devices/{deviceId}/recalculate",
            null,
            RecalculateResponse.class,
            deviceId
        );

        assertThat(recalculated.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(recalculated.getBody()).isNotNull();
        assertThat(recalculated.getBody().status()).isEqualTo("completed");
        assertThat(recalculated.getBody().jobId()).isNotNull();
        org.mockito.ArgumentCaptor<Instant> windowEndCaptor = org.mockito.ArgumentCaptor.forClass(
            Instant.class
        );
        verify(telemetryClient, atLeastOnce()).readings(
            eq(deviceId),
            eq("activePowerW"),
            any(Instant.class),
            windowEndCaptor.capture()
        );
        assertThat(windowEndCaptor.getAllValues().getFirst()).isAfterOrEqualTo(requestStartedAt);

        ResponseEntity<BaselineResponse> baseline = restTemplate.getForEntity(
            "/analytics/devices/{deviceId}/baseline",
            BaselineResponse.class,
            deviceId
        );
        assertThat(baseline.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(baseline.getBody()).isNotNull();
        assertThat(baseline.getBody().mean()).isEqualTo(130);
        assertThat(baseline.getBody().median()).isEqualTo(100);
        assertThat(baseline.getBody().p90()).isEqualTo(100);
        assertThat(baseline.getBody().sampleCount()).isEqualTo(10);
        assertThat(
            baselineRepository.findFirstByDeviceIdOrderByCalculatedAtDesc(deviceId)
        ).hasValueSatisfying(entity -> {
            assertThat(entity.getMetric()).isEqualTo("activePowerW");
            assertThat(entity.getPeriod()).isEqualTo("last_24h");
            assertThat(entity.getAlgorithmVersion()).isEqualTo("baseline-basic-v1");
            assertThat(entity.getMean()).isEqualTo(130);
            assertThat(entity.getSampleCount()).isEqualTo(10);
        });

        ResponseEntity<AnomalyResponse[]> anomalies = restTemplate.getForEntity(
            "/analytics/devices/{deviceId}/anomalies",
            AnomalyResponse[].class,
            deviceId
        );
        assertThat(anomalies.getBody())
            .extracting(AnomalyResponse::type)
            .containsExactlyInAnyOrder("POWER_SPIKE", "CONSUMPTION_GROWTH");

        ResponseEntity<FeatureSetResponse[]> features = restTemplate.getForEntity(
            "/analytics/devices/{deviceId}/features",
            FeatureSetResponse[].class,
            deviceId
        );
        assertThat(features.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(features.getBody()).hasSize(1);
        assertThat(features.getBody()[0].features())
            .containsEntry("metric", "activePowerW")
            .containsEntry("sampleCount", 10);

        ResponseEntity<RiskResponse> risk = restTemplate.getForEntity(
            "/analytics/devices/{deviceId}/risk",
            RiskResponse.class,
            deviceId
        );
        assertThat(risk.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(risk.getBody()).isNotNull();
        assertThat(risk.getBody().explanations()).hasSize(2);

        ResponseEntity<RecommendationResponse[]> recommendations = restTemplate.getForEntity(
            "/analytics/devices/{deviceId}/recommendations",
            RecommendationResponse[].class,
            deviceId
        );
        assertThat(recommendations.getBody()).hasSize(2);

        ResponseEntity<PredictionResponse> prediction = restTemplate.getForEntity(
            "/analytics/devices/{deviceId}/predictions/latest",
            PredictionResponse.class,
            deviceId
        );
        assertThat(prediction.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(prediction.getBody()).isNotNull();
        assertThat(prediction.getBody().modelName()).isEqualTo("voltcanary-baseline-heuristic");
        assertThat(prediction.getBody().modelVersion()).isEqualTo("baseline-heuristic-v1");
        assertThat(prediction.getBody().predictionStatus()).isEqualTo(
            PredictionStatus.BASELINE_HEURISTIC
        );
        assertThat(prediction.getBody().confidence()).isEqualTo(0.5);
        assertThat(prediction.getBody().inputHash()).isEqualTo("ml-input-hash");
        assertThat(prediction.getBody().signals()).hasSize(1);

        restTemplate.postForEntity(
            "/analytics/devices/{deviceId}/recalculate",
            null,
            RecalculateResponse.class,
            deviceId
        );

        assertThat(
            anomalyRepository.findTop100ByDeviceIdAndStatusOrderByDetectedAtDesc(
                deviceId,
                FindingStatus.ACTIVE
            )
        )
            .hasSize(2)
            .allSatisfy(anomaly -> {
                assertThat(anomaly.getRuleId()).isNotBlank();
                assertThat(anomaly.getRuleVersion()).isEqualTo("rules-v1");
            });
        assertThat(
            anomalyRepository.findTop100ByDeviceIdAndStatusOrderByDetectedAtDesc(
                deviceId,
                FindingStatus.SUPERSEDED
            )
        ).hasSize(2);
        assertThat(
            recommendationRepository.findTop100ByDeviceIdAndStatusOrderByCreatedAtDesc(
                deviceId,
                FindingStatus.ACTIVE
            )
        ).hasSize(2);
        assertThat(
            recommendationRepository.findTop100ByDeviceIdAndStatusOrderByCreatedAtDesc(
                deviceId,
                FindingStatus.SUPERSEDED
            )
        ).hasSize(2);
    }

    @Test
    void eventTriggeredRecalculationUsesDeterministicWindowBucket() {
        UUID deviceId = UUID.randomUUID();
        Instant eventTime = Instant.parse("2026-05-29T10:17:42Z");
        Instant expectedWindowEnd = Instant.parse("2026-05-29T11:00:00Z");
        when(
            telemetryClient.readings(
                eq(deviceId),
                eq("activePowerW"),
                any(Instant.class),
                any(Instant.class)
            )
        ).thenReturn(
            new TelemetryChartResponse(
                deviceId,
                "activePowerW",
                List.of(point(eventTime.minusSeconds(60), 100), point(eventTime, 140))
            )
        );

        var response = jobService.enqueueRecalculation(deviceId, eventTime);

        assertThat(response.status()).isEqualTo(AnalyticsJobStatus.COMPLETED);
        verify(telemetryClient).readings(
            eq(deviceId),
            eq("activePowerW"),
            eq(expectedWindowEnd.minus(Duration.ofHours(24))),
            eq(expectedWindowEnd)
        );
        assertThat(jobRepository.findById(response.id())).hasValueSatisfying(job -> {
            assertThat(job.getWindowStart()).isEqualTo(
                expectedWindowEnd.minus(Duration.ofHours(24))
            );
            assertThat(job.getWindowEnd()).isEqualTo(expectedWindowEnd);
            assertThat(job.getInputHash()).isNotBlank();
        });
    }

    @Test
    void recalculatePersistsUnavailablePredictionWhenMlReturnsNull() {
        UUID deviceId = UUID.randomUUID();
        Instant start = Instant.parse("2026-05-13T00:00:00Z");
        when(
            telemetryClient.readings(
                eq(deviceId),
                eq("activePowerW"),
                any(Instant.class),
                any(Instant.class)
            )
        ).thenReturn(
            new TelemetryChartResponse(
                deviceId,
                "activePowerW",
                List.of(point(start, 100), point(start.plusSeconds(60), 120))
            )
        );
        when(
            mlClient.requestPrediction(
                eq(deviceId),
                any(Instant.class),
                any(),
                org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
                org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
                org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
                org.mockito.ArgumentMatchers.<MlInferenceModelPreference>any()
            )
        ).thenReturn(null);

        ResponseEntity<RecalculateResponse> recalculated = restTemplate.postForEntity(
            "/analytics/devices/{deviceId}/recalculate",
            null,
            RecalculateResponse.class,
            deviceId
        );

        assertThat(recalculated.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(recalculated.getBody()).isNotNull();
        assertThat(recalculated.getBody().status()).isEqualTo("completed");
        assertThat(
            predictionResultRepository.findFirstByDeviceIdOrderByCreatedAtDesc(deviceId)
        ).hasValueSatisfying(prediction -> {
            assertThat(prediction.getModelName()).isEqualTo("ml-unavailable");
            assertThat(prediction.getStatus()).isEqualTo(PredictionStatus.UNAVAILABLE);
            assertThat(prediction.getInputHash()).isNotBlank();
        });
    }

    @Test
    void recalculatePassesMaintenanceExclusionsToMl() {
        UUID deviceId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        UUID maintenanceWindowId = UUID.randomUUID();
        Instant start = Instant.now();
        maintenanceWindowProjectionService.project(
            new MaintenanceWindowChangedEvent(
                UUID.randomUUID(),
                "v1",
                MaintenanceWindowEventType.MAINTENANCE_WINDOW_CREATED,
                maintenanceWindowId,
                accountId,
                deviceId,
                "Planned work",
                null,
                start.minusSeconds(60),
                start.plusSeconds(600),
                true,
                false,
                true,
                null,
                null,
                1,
                null,
                "device-service",
                UUID.randomUUID(),
                start.minusSeconds(120)
            )
        );
        when(
            telemetryClient.readings(
                eq(deviceId),
                eq("activePowerW"),
                any(Instant.class),
                any(Instant.class)
            )
        ).thenReturn(
            new TelemetryChartResponse(
                deviceId,
                "activePowerW",
                List.of(point(start, 100), point(start.plusSeconds(60), 120))
            )
        );

        restTemplate.postForEntity(
            "/analytics/devices/{deviceId}/recalculate",
            null,
            RecalculateResponse.class,
            deviceId
        );

        org.mockito.ArgumentCaptor<List<MlExcludedInterval>> exclusionsCaptor =
            org.mockito.ArgumentCaptor.forClass(List.class);
        verify(mlClient).requestPrediction(
            eq(deviceId),
            any(Instant.class),
            any(),
            exclusionsCaptor.capture(),
            org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
            org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
            org.mockito.ArgumentMatchers.<MlInferenceModelPreference>any()
        );
        assertThat(exclusionsCaptor.getValue())
            .extracting(MlExcludedInterval::maintenanceWindowId)
            .containsExactly(maintenanceWindowId);
    }

    @Test
    void recalculateSkipsMlWhenRuleBasedOnlyModeIsConfigured() {
        UUID deviceId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        saveDeviceMlSettings(
            accountId,
            deviceId,
            new MlSettingsRequest(
                false,
                PredictionMode.RULE_BASED_ONLY,
                0.6,
                MaintenanceMlBehavior.REDUCE_CONFIDENCE,
                true
            )
        );
        Instant start = Instant.parse("2026-05-13T00:00:00Z");
        when(
            telemetryClient.readings(
                eq(deviceId),
                eq("activePowerW"),
                any(Instant.class),
                any(Instant.class)
            )
        ).thenReturn(
            new TelemetryChartResponse(
                deviceId,
                "activePowerW",
                List.of(point(start, 100), point(start.plusSeconds(60), 120))
            )
        );

        restTemplate.postForEntity(
            "/analytics/devices/{deviceId}/recalculate",
            null,
            RecalculateResponse.class,
            deviceId
        );

        verify(mlClient, never()).requestPrediction(
            eq(deviceId),
            any(Instant.class),
            any(),
            org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
            org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
            org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
            org.mockito.ArgumentMatchers.<MlInferenceModelPreference>any()
        );
        assertThat(
            predictionResultRepository.findFirstByDeviceIdOrderByCreatedAtDesc(deviceId)
        ).hasValueSatisfying(prediction ->
            assertThat(prediction.getStatus()).isEqualTo(PredictionStatus.DISABLED)
        );
    }

    @Test
    void recalculateSendsModelOnlyPreferenceWhenBaselineHeuristicIsDisallowed() {
        UUID deviceId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        saveDeviceMlSettings(
            accountId,
            deviceId,
            new MlSettingsRequest(
                true,
                PredictionMode.MODEL_ONLY,
                0.6,
                MaintenanceMlBehavior.REDUCE_CONFIDENCE,
                true
            )
        );
        Instant start = Instant.parse("2026-05-13T00:00:00Z");
        when(
            telemetryClient.readings(
                eq(deviceId),
                eq("activePowerW"),
                any(Instant.class),
                any(Instant.class)
            )
        ).thenReturn(
            new TelemetryChartResponse(
                deviceId,
                "activePowerW",
                List.of(point(start, 100), point(start.plusSeconds(60), 120))
            )
        );
        when(
            mlClient.requestPrediction(
                eq(deviceId),
                any(Instant.class),
                any(),
                org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
                org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
                org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
                org.mockito.ArgumentMatchers.<MlInferenceModelPreference>any()
            )
        ).thenReturn(
            new MlInferenceResponse(
                deviceId,
                "trained-model",
                "v2",
                MlRuntimeModelType.TRAINED_TABULAR_ANOMALY,
                "READY",
                MlInferenceStatus.TRAINED_MODEL,
                0.2,
                0.1,
                MlInferenceRiskLevel.LOW,
                0.9,
                List.of(),
                List.of(),
                List.of(),
                "model-input-hash"
            )
        );

        restTemplate.postForEntity(
            "/analytics/devices/{deviceId}/recalculate",
            null,
            RecalculateResponse.class,
            deviceId
        );

        org.mockito.ArgumentCaptor<MlInferenceModelPreference> preferenceCaptor =
            org.mockito.ArgumentCaptor.forClass(MlInferenceModelPreference.class);
        verify(mlClient).requestPrediction(
            eq(deviceId),
            any(Instant.class),
            any(),
            org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
            org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
            org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
            preferenceCaptor.capture()
        );
        assertThat(InferenceTestContext.asMap(preferenceCaptor.getValue()))
            .containsEntry("allowBaselineHeuristic", false)
            .containsEntry("predictionMode", "MODEL_ONLY");
    }

    @Test
    void recalculateRoutesInferenceToActiveDeploymentPolicy() {
        UUID deviceId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        MlModelVersion model = saveModel(accountId, MlModelStatus.ACTIVE);
        MlDeploymentPolicy policy = savePolicy(
            accountId,
            deviceId,
            model.getId(),
            MlDeploymentMode.ACTIVE,
            true
        );
        saveDeviceMlSettings(
            accountId,
            deviceId,
            new MlSettingsRequest(
                true,
                PredictionMode.MODEL_OR_BASELINE_HEURISTIC,
                0.6,
                MaintenanceMlBehavior.REDUCE_CONFIDENCE,
                true
            )
        );
        Instant start = Instant.parse("2026-05-13T00:00:00Z");
        when(
            telemetryClient.readings(
                eq(deviceId),
                eq("activePowerW"),
                any(Instant.class),
                any(Instant.class)
            )
        ).thenReturn(
            new TelemetryChartResponse(
                deviceId,
                "activePowerW",
                List.of(point(start, 100), point(start.plusSeconds(60), 180))
            )
        );
        when(
            mlClient.requestPrediction(
                eq(deviceId),
                any(Instant.class),
                any(),
                org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
                org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
                org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
                org.mockito.ArgumentMatchers.<MlInferenceModelPreference>any()
            )
        ).thenReturn(modelResponse(deviceId, "trained-input-hash"));

        restTemplate.postForEntity(
            "/analytics/devices/{deviceId}/recalculate",
            null,
            RecalculateResponse.class,
            deviceId
        );

        org.mockito.ArgumentCaptor<MlInferenceModelPreference> preferenceCaptor =
            org.mockito.ArgumentCaptor.forClass(MlInferenceModelPreference.class);
        verify(mlClient).requestPrediction(
            eq(deviceId),
            any(Instant.class),
            any(),
            org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
            org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
            org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
            preferenceCaptor.capture()
        );
        assertThat(InferenceTestContext.asMap(preferenceCaptor.getValue()))
            .containsEntry("deploymentMode", "ACTIVE")
            .containsEntry("policySource", "DEVICE")
            .containsEntry("policyId", policy.getId().toString())
            .containsEntry("modelVersionId", model.getId().toString())
            .containsEntry("modelVersion", "1")
            .containsEntry("modelType", "trained_tabular_anomaly")
            .containsEntry("manifestUri", "s3://voltcanary-test/model-manifest.json")
            .containsEntry("artifactUri", "s3://voltcanary-test/model.bin")
            .containsEntry("artifactHash", "artifact-hash")
            .containsEntry("artifactSizeBytes", 1234L);
        assertThat(
            predictionResultRepository.findFirstByDeviceIdOrderByCreatedAtDesc(deviceId)
        ).hasValueSatisfying(prediction -> {
            assertThat(prediction.getModelId()).isEqualTo(model.getId());
            assertThat(prediction.getPolicySource()).isEqualTo("DEVICE");
            assertThat(prediction.getFallbackReason()).isEqualTo(PredictionFallbackReason.NONE);
            assertThat(prediction.isShadowPrediction()).isFalse();
            assertThat(prediction.getInputHash()).isEqualTo("trained-input-hash");
            assertThat(prediction.getPredictionJson()).contains("\"deploymentMode\":\"ACTIVE\"");
        });
    }

    @Test
    void recalculateResolvesDeviceTypeDeploymentPolicyFromDeviceMetadata() {
        UUID deviceId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        MlModelVersion model = saveModel(accountId, MlModelStatus.ACTIVE);
        MlDeploymentPolicy policy = saveDeviceTypePolicy(
            accountId,
            "washer",
            model.getId(),
            MlDeploymentMode.ACTIVE,
            true,
            null
        );
        when(deviceMetadataClient.metadata(deviceId)).thenReturn(
            new DeviceMetadataClient.DeviceMetadata(deviceId, accountId, null, "washer", "ACTIVE")
        );
        saveDeviceMlSettings(
            accountId,
            deviceId,
            new MlSettingsRequest(
                true,
                PredictionMode.MODEL_OR_BASELINE_HEURISTIC,
                0.6,
                MaintenanceMlBehavior.REDUCE_CONFIDENCE,
                true
            )
        );
        Instant start = Instant.parse("2026-05-13T00:00:00Z");
        when(
            telemetryClient.readings(
                eq(deviceId),
                eq("activePowerW"),
                any(Instant.class),
                any(Instant.class)
            )
        ).thenReturn(
            new TelemetryChartResponse(
                deviceId,
                "activePowerW",
                List.of(point(start, 100), point(start.plusSeconds(60), 180))
            )
        );
        when(
            mlClient.requestPrediction(
                eq(deviceId),
                any(Instant.class),
                any(),
                org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
                org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
                org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
                org.mockito.ArgumentMatchers.<MlInferenceModelPreference>any()
            )
        ).thenReturn(modelResponse(deviceId, "device-type-input-hash"));

        restTemplate.postForEntity(
            "/analytics/devices/{deviceId}/recalculate",
            null,
            RecalculateResponse.class,
            deviceId
        );

        org.mockito.ArgumentCaptor<Map<String, Object>> metricsCaptor =
            org.mockito.ArgumentCaptor.forClass(Map.class);
        org.mockito.ArgumentCaptor<MlInferenceModelPreference> preferenceCaptor =
            org.mockito.ArgumentCaptor.forClass(MlInferenceModelPreference.class);
        verify(mlClient).requestPrediction(
            eq(deviceId),
            any(Instant.class),
            metricsCaptor.capture(),
            org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
            org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
            org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
            preferenceCaptor.capture()
        );
        assertThat(metricsCaptor.getValue()).containsEntry("deviceType", "washer");
        assertThat(InferenceTestContext.asMap(preferenceCaptor.getValue()))
            .containsEntry("policySource", "DEVICE_TYPE")
            .containsEntry("policyId", policy.getId().toString())
            .containsEntry("resolvedDeviceType", "washer");
        assertThat(
            predictionResultRepository.findFirstByDeviceIdOrderByCreatedAtDesc(deviceId)
        ).hasValueSatisfying(prediction -> {
            assertThat(prediction.getPolicySource()).isEqualTo("DEVICE_TYPE");
            assertThat(prediction.getPredictionJson())
                .contains("\"resolvedDeviceType\":\"washer\"")
                .contains("\"predictionPath\":\"ACTIVE\"");
        });
    }

    @Test
    void recalculateResolvesAccountSystemAndFallbackPoliciesAtRuntime() {
        UUID accountDeviceId = UUID.randomUUID();
        UUID systemDeviceId = UUID.randomUUID();
        UUID fallbackDeviceId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        MlModelVersion accountModel = saveModel(accountId, MlModelStatus.ACTIVE);
        MlModelVersion systemModel = saveModel(accountId, MlModelStatus.ACTIVE);
        MlDeploymentPolicy accountPolicy = saveAccountPolicy(
            accountId,
            accountModel.getId(),
            MlDeploymentMode.ACTIVE,
            true
        );
        MlDeploymentPolicy systemPolicy = saveSystemPolicy(
            systemModel.getId(),
            MlDeploymentMode.ACTIVE,
            true
        );
        stubDevice(accountDeviceId, accountId, "washer");
        stubDevice(systemDeviceId, accountId, "washer");
        stubDevice(fallbackDeviceId, accountId, "washer");
        saveDefaultDeviceMlSettings(accountId, accountDeviceId);
        saveDefaultDeviceMlSettings(accountId, systemDeviceId);
        saveDefaultDeviceMlSettings(accountId, fallbackDeviceId);
        stubTelemetry(accountDeviceId);
        stubTelemetry(systemDeviceId);
        stubTelemetry(fallbackDeviceId);
        when(
            mlClient.requestPrediction(
                eq(accountDeviceId),
                any(Instant.class),
                any(),
                org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
                org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
                org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
                org.mockito.ArgumentMatchers.<MlInferenceModelPreference>any()
            )
        ).thenReturn(modelResponse(accountDeviceId, "account-policy-input-hash"));
        when(
            mlClient.requestPrediction(
                eq(systemDeviceId),
                any(Instant.class),
                any(),
                org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
                org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
                org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
                org.mockito.ArgumentMatchers.<MlInferenceModelPreference>any()
            )
        ).thenReturn(modelResponse(systemDeviceId, "system-policy-input-hash"));

        restTemplate.postForEntity(
            "/analytics/devices/{deviceId}/recalculate",
            null,
            RecalculateResponse.class,
            accountDeviceId
        );
        deploymentPolicyRepository.delete(accountPolicy);
        restTemplate.postForEntity(
            "/analytics/devices/{deviceId}/recalculate",
            null,
            RecalculateResponse.class,
            systemDeviceId
        );
        deploymentPolicyRepository.delete(systemPolicy);
        restTemplate.postForEntity(
            "/analytics/devices/{deviceId}/recalculate",
            null,
            RecalculateResponse.class,
            fallbackDeviceId
        );

        assertLatestPolicyTrace(accountDeviceId, "ACCOUNT", "ACTIVE", "ACTIVE", "");
        assertLatestPolicyTrace(systemDeviceId, "SYSTEM", "ACTIVE", "ACTIVE", "");
        assertLatestPolicyTrace(
            fallbackDeviceId,
            "",
            "DISABLED",
            "FALLBACK",
            "BASELINE_HEURISTIC_FALLBACK"
        );
    }

    @Test
    void recalculateExcludesDeviceOutsideCanaryCohortDeterministically() {
        UUID deviceId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        MlModelVersion model = saveModel(accountId, MlModelStatus.ACTIVE);
        saveDeviceTypePolicy(accountId, "washer", model.getId(), MlDeploymentMode.CANARY, true, 0);
        when(deviceMetadataClient.metadata(deviceId)).thenReturn(
            new DeviceMetadataClient.DeviceMetadata(deviceId, accountId, null, "washer", "ACTIVE")
        );
        saveDeviceMlSettings(
            accountId,
            deviceId,
            new MlSettingsRequest(
                true,
                PredictionMode.MODEL_OR_BASELINE_HEURISTIC,
                0.6,
                MaintenanceMlBehavior.REDUCE_CONFIDENCE,
                true
            )
        );
        Instant start = Instant.parse("2026-05-13T00:00:00Z");
        when(
            telemetryClient.readings(
                eq(deviceId),
                eq("activePowerW"),
                any(Instant.class),
                any(Instant.class)
            )
        ).thenReturn(
            new TelemetryChartResponse(
                deviceId,
                "activePowerW",
                List.of(point(start, 100), point(start.plusSeconds(60), 180))
            )
        );

        restTemplate.postForEntity(
            "/analytics/devices/{deviceId}/recalculate",
            null,
            RecalculateResponse.class,
            deviceId
        );

        verify(mlClient, never()).requestPrediction(
            eq(deviceId),
            any(Instant.class),
            any(),
            org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
            org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
            org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
            org.mockito.ArgumentMatchers.<MlInferenceModelPreference>any()
        );
        assertThat(
            predictionResultRepository.findFirstByDeviceIdOrderByCreatedAtDesc(deviceId)
        ).hasValueSatisfying(prediction -> {
            assertThat(prediction.getStatus()).isEqualTo(PredictionStatus.CANARY_NOT_INCLUDED);
            assertThat(prediction.getFallbackReason()).isEqualTo(
                PredictionFallbackReason.CANARY_NOT_INCLUDED
            );
            assertThat(prediction.getPredictionJson())
                .contains("\"deploymentMode\":\"CANARY\"")
                .contains("\"canaryPercent\":0")
                .contains("\"canaryIncluded\":false")
                .contains("\"predictionPath\":\"FALLBACK\"");
        });
    }

    @Test
    void recalculateIncludesOnlyDeterministicallySelectedCanaryDevices() {
        UUID accountId = UUID.randomUUID();
        MlModelVersion model = saveModel(accountId, MlModelStatus.ACTIVE);
        saveDeviceTypePolicy(accountId, "washer", model.getId(), MlDeploymentMode.CANARY, true, 50);
        UUID includedDeviceId = deviceIdForCanaryBucket(accountId, model.getId(), 50, true);
        UUID excludedDeviceId = deviceIdForCanaryBucket(accountId, model.getId(), 50, false);
        stubDevice(includedDeviceId, accountId, "washer");
        stubDevice(excludedDeviceId, accountId, "washer");
        saveDefaultDeviceMlSettings(accountId, includedDeviceId);
        saveDefaultDeviceMlSettings(accountId, excludedDeviceId);
        stubTelemetry(includedDeviceId);
        stubTelemetry(excludedDeviceId);
        when(
            mlClient.requestPrediction(
                eq(includedDeviceId),
                any(Instant.class),
                any(),
                org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
                org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
                org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
                org.mockito.ArgumentMatchers.<MlInferenceModelPreference>any()
            )
        ).thenReturn(modelResponse(includedDeviceId, "canary-included-input-hash"));

        restTemplate.postForEntity(
            "/analytics/devices/{deviceId}/recalculate",
            null,
            RecalculateResponse.class,
            includedDeviceId
        );
        restTemplate.postForEntity(
            "/analytics/devices/{deviceId}/recalculate",
            null,
            RecalculateResponse.class,
            excludedDeviceId
        );

        verify(mlClient).requestPrediction(
            eq(includedDeviceId),
            any(Instant.class),
            any(),
            org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
            org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
            org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
            org.mockito.ArgumentMatchers.<MlInferenceModelPreference>any()
        );
        verify(mlClient, never()).requestPrediction(
            eq(excludedDeviceId),
            any(Instant.class),
            any(),
            org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
            org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
            org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
            org.mockito.ArgumentMatchers.<MlInferenceModelPreference>any()
        );
        assertThat(
            predictionResultRepository.findFirstByDeviceIdOrderByCreatedAtDesc(includedDeviceId)
        ).hasValueSatisfying(prediction ->
            assertThat(prediction.getPredictionJson())
                .contains("\"deploymentMode\":\"CANARY\"")
                .contains("\"canaryPercent\":50")
                .contains("\"canaryIncluded\":true")
                .contains("\"predictionPath\":\"CANARY\"")
        );
        assertThat(
            predictionResultRepository.findFirstByDeviceIdOrderByCreatedAtDesc(excludedDeviceId)
        ).hasValueSatisfying(prediction ->
            assertThat(prediction.getPredictionJson())
                .contains("\"deploymentMode\":\"CANARY\"")
                .contains("\"canaryPercent\":50")
                .contains("\"canaryIncluded\":false")
                .contains("\"predictionPath\":\"FALLBACK\"")
        );
    }

    @Test
    void recalculatePersistsFailurePredictionContractAndTraceability() {
        UUID deviceId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        MlModelVersion model = saveFailureModel(accountId, MlModelStatus.ACTIVE);
        savePolicy(accountId, deviceId, model.getId(), MlDeploymentMode.ACTIVE, true);
        saveDeviceMlSettings(
            accountId,
            deviceId,
            new MlSettingsRequest(
                true,
                PredictionMode.MODEL_OR_BASELINE_HEURISTIC,
                0.6,
                MaintenanceMlBehavior.REDUCE_CONFIDENCE,
                true
            )
        );
        Instant start = Instant.parse("2026-05-13T00:00:00Z");
        when(
            telemetryClient.readings(
                eq(deviceId),
                eq("activePowerW"),
                any(Instant.class),
                any(Instant.class)
            )
        ).thenReturn(
            new TelemetryChartResponse(
                deviceId,
                "activePowerW",
                List.of(point(start, 100), point(start.plusSeconds(60), 180))
            )
        );
        when(
            mlClient.requestPrediction(
                eq(deviceId),
                any(Instant.class),
                any(),
                org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
                org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
                org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
                org.mockito.ArgumentMatchers.<MlInferenceModelPreference>any()
            )
        ).thenReturn(
            failureModelResponse(deviceId, model.getId().toString(), "failure-input-hash")
        );

        restTemplate.postForEntity(
            "/analytics/devices/{deviceId}/recalculate",
            null,
            RecalculateResponse.class,
            deviceId
        );

        org.mockito.ArgumentCaptor<MlInferenceModelPreference> preferenceCaptor =
            org.mockito.ArgumentCaptor.forClass(MlInferenceModelPreference.class);
        verify(mlClient).requestPrediction(
            eq(deviceId),
            any(Instant.class),
            any(),
            org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
            org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
            org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
            preferenceCaptor.capture()
        );
        assertThat(InferenceTestContext.asMap(preferenceCaptor.getValue()))
            .containsEntry("modelVersion", "1")
            .containsEntry("modelType", "trained_failure_prediction");
        assertThat(
            predictionResultRepository.findFirstByDeviceIdOrderByCreatedAtDesc(deviceId)
        ).hasValueSatisfying(prediction -> {
            assertThat(prediction.getModelId()).isEqualTo(model.getId());
            assertThat(prediction.getStatus()).isEqualTo(PredictionStatus.TRAINED_MODEL);
            assertThat(prediction.getAnomalyScore()).isEqualTo(0.0);
            assertThat(prediction.getDegradationScore()).isEqualTo(0.0);
            assertThat(prediction.getPredictionJson())
                .contains("\"modelFamily\":\"FAILURE_PREDICTION\"")
                .contains("\"failureRiskScore\":0.37")
                .contains("\"failureHorizonDays\":30")
                .contains("\"failureRiskBand\":\"MEDIUM\"")
                .contains("\"riskDrivers\"")
                .contains("\"trainingDataWindow\"")
                .contains("\"labelCoverage\":0.86");
        });
        ResponseEntity<PredictionResponse> latest = restTemplate.getForEntity(
            "/analytics/devices/{deviceId}/predictions/latest",
            PredictionResponse.class,
            deviceId
        );
        assertThat(latest.getStatusCode()).isEqualTo(HttpStatus.OK);
        PredictionResponse body = latest.getBody();
        assertThat(body).isNotNull();
        assertThat(body.modelVersionId()).isEqualTo(model.getId().toString());
        assertThat(body.modelFamily()).isEqualTo("FAILURE_PREDICTION");
        assertThat(body.failureRiskScore()).isEqualTo(0.37);
        assertThat(body.failureHorizonDays()).isEqualTo(30);
        assertThat(body.failureRiskBand()).isEqualTo(FailureRiskBand.MEDIUM);
        assertThat(body.labelCoverage()).isEqualTo(0.86);
        assertThat(body.riskDrivers()).hasSize(2);
        assertThat(body.riskDrivers().get(0).feature()).isEqualTo("activePowerW_rolling_mean");
        assertThat(body.riskDrivers().get(0).direction()).isEqualTo(
            RiskDriverDirection.INCREASES_RISK
        );
        assertThat(body.riskDrivers().get(0).contribution()).isEqualTo(0.42);
        assertThat(body.trainingDataWindow())
            .containsEntry("datasetVersionId", "dataset-failure-known-outcomes-v1")
            .containsEntry("approvalStatus", "PASSED");
        assertThat(body.anomalyScore()).isEqualTo(0.0);
        assertThat(body.degradationScore()).isEqualTo(0.0);
        assertThat(body.inputHash()).isEqualTo("failure-input-hash");
    }

    @Test
    void recalculatePersistsShadowPredictionWithoutReplacingActiveRiskScoring() {
        UUID deviceId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        MlModelVersion model = saveModel(accountId, MlModelStatus.ACTIVE);
        savePolicy(accountId, deviceId, model.getId(), MlDeploymentMode.SHADOW, true);
        saveDeviceMlSettings(
            accountId,
            deviceId,
            new MlSettingsRequest(
                true,
                PredictionMode.MODEL_OR_BASELINE_HEURISTIC,
                0.6,
                MaintenanceMlBehavior.REDUCE_CONFIDENCE,
                true
            )
        );
        Instant start = Instant.parse("2026-05-13T00:00:00Z");
        when(
            telemetryClient.readings(
                eq(deviceId),
                eq("activePowerW"),
                any(Instant.class),
                any(Instant.class)
            )
        ).thenReturn(
            new TelemetryChartResponse(
                deviceId,
                "activePowerW",
                List.of(point(start, 100), point(start.plusSeconds(60), 180))
            )
        );
        when(
            mlClient.requestPrediction(
                eq(deviceId),
                any(Instant.class),
                any(),
                org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
                org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
                org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
                org.mockito.ArgumentMatchers.<MlInferenceModelPreference>any()
            )
        ).thenReturn(modelResponse(deviceId, "shadow-input-hash"));

        restTemplate.postForEntity(
            "/analytics/devices/{deviceId}/recalculate",
            null,
            RecalculateResponse.class,
            deviceId
        );

        assertThat(predictionResultRepository.findTop100ByDeviceIdOrderByCreatedAtDesc(deviceId))
            .filteredOn(prediction -> prediction.getModelId().equals(model.getId()))
            .hasSize(2)
            .anySatisfy(prediction -> {
                assertThat(prediction.isShadowPrediction()).isTrue();
                assertThat(prediction.getStatus()).isEqualTo(PredictionStatus.SHADOW);
                assertThat(prediction.getInputHash()).isNotBlank();
                assertThat(prediction.getPredictionJson()).contains("\"shadowPrediction\":true");
            })
            .anySatisfy(prediction -> {
                assertThat(prediction.isShadowPrediction()).isFalse();
                assertThat(prediction.getModelName()).isEqualTo("ml-unavailable");
                assertThat(prediction.getFallbackReason()).isEqualTo(
                    PredictionFallbackReason.ML_UNAVAILABLE_OR_BASELINE_FALLBACK
                );
                assertThat(prediction.getPredictionJson()).contains(
                    "\"deploymentMode\":\"SHADOW\""
                );
            });
        ResponseEntity<PredictionResponse> latest = restTemplate.getForEntity(
            "/analytics/devices/{deviceId}/predictions/latest",
            PredictionResponse.class,
            deviceId
        );
        assertThat(latest.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(latest.getBody()).isNotNull();
        assertThat(latest.getBody().modelName()).isEqualTo("ml-unavailable");
    }

    @Test
    void recalculateSuppressesMlDuringMaintenanceWhenConfigured() {
        UUID deviceId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        UUID maintenanceWindowId = UUID.randomUUID();
        saveDeviceMlSettings(
            accountId,
            deviceId,
            new MlSettingsRequest(
                true,
                PredictionMode.MODEL_OR_BASELINE_HEURISTIC,
                0.6,
                MaintenanceMlBehavior.SUPPRESS_ML,
                true
            )
        );
        Instant start = Instant.now();
        maintenanceWindowProjectionService.project(
            new MaintenanceWindowChangedEvent(
                UUID.randomUUID(),
                "v1",
                MaintenanceWindowEventType.MAINTENANCE_WINDOW_CREATED,
                maintenanceWindowId,
                accountId,
                deviceId,
                "Planned work",
                null,
                start.minusSeconds(60),
                start.plusSeconds(600),
                true,
                false,
                true,
                null,
                null,
                1,
                null,
                "device-service",
                UUID.randomUUID(),
                start.minusSeconds(120)
            )
        );
        when(
            telemetryClient.readings(
                eq(deviceId),
                eq("activePowerW"),
                any(Instant.class),
                any(Instant.class)
            )
        ).thenReturn(
            new TelemetryChartResponse(
                deviceId,
                "activePowerW",
                List.of(point(start, 100), point(start.plusSeconds(60), 120))
            )
        );

        restTemplate.postForEntity(
            "/analytics/devices/{deviceId}/recalculate",
            null,
            RecalculateResponse.class,
            deviceId
        );

        verify(mlClient, never()).requestPrediction(
            eq(deviceId),
            any(Instant.class),
            any(),
            org.mockito.ArgumentMatchers.<List<MlExcludedInterval>>any(),
            org.mockito.ArgumentMatchers.<MlInferenceBaseline>any(),
            org.mockito.ArgumentMatchers.<MlInferenceRecentWindow>any(),
            org.mockito.ArgumentMatchers.<MlInferenceModelPreference>any()
        );
        assertThat(
            predictionResultRepository.findFirstByDeviceIdOrderByCreatedAtDesc(deviceId)
        ).hasValueSatisfying(prediction ->
            assertThat(prediction.getStatus()).isEqualTo(PredictionStatus.SUPPRESSED_MAINTENANCE)
        );
    }

    @Test
    void mlSettingsUpdateRejectsUsersWithoutWriteRole() {
        HttpHeaders headers = mlSettingsHeaders(UUID.randomUUID());
        headers.setBearerAuth(
            com.voltcanary.common.test.SignedUserTokens.create(
                UUID.fromString(headers.getFirst("X-User-Id")),
                "actor@example.invalid",
                "SUPPORT"
            )
        );
        ResponseEntity<String> response = restTemplate.exchange(
            "/analytics/ml-settings",
            HttpMethod.PUT,
            new HttpEntity<>(
                new MlSettingsRequest(
                    true,
                    PredictionMode.MODEL_ONLY,
                    0.6,
                    MaintenanceMlBehavior.REDUCE_CONFIDENCE,
                    true
                ),
                headers
            ),
            String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).doesNotContain("localhost").doesNotContain("Exception");
    }

    private void saveDeviceMlSettings(UUID accountId, UUID deviceId, MlSettingsRequest request) {
        org.mockito.Mockito.doReturn(accountId)
            .when(accountAccess)
            .accountIdForDevice(
                org.mockito.ArgumentMatchers.eq(deviceId),
                org.mockito.ArgumentMatchers.nullable(String.class)
            );
        ResponseEntity<String> response = restTemplate.exchange(
            "/analytics/ml-settings/devices/{deviceId}",
            HttpMethod.PUT,
            new HttpEntity<>(request, mlSettingsHeaders(accountId)),
            String.class,
            deviceId
        );
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private com.voltcanary.analytics.service.AnalyticsAccessService accountAccess;

    private HttpHeaders mlSettingsHeaders(UUID accountId) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Account-Id", accountId.toString());
        headers.set("X-User-Id", UUID.randomUUID().toString());
        org.mockito.Mockito.doReturn(accountId)
            .when(accountAccess)
            .accountIdForUser(
                org.mockito.ArgumentMatchers.eq(headers.getFirst("X-User-Id")),
                org.mockito.ArgumentMatchers.nullable(String.class)
            );
        headers.setBearerAuth(
            com.voltcanary.common.test.SignedUserTokens.create(
                UUID.fromString(headers.getFirst("X-User-Id")),
                "actor@example.invalid",
                "ADMIN"
            )
        );
        return headers;
    }

    private void saveDefaultDeviceMlSettings(UUID accountId, UUID deviceId) {
        saveDeviceMlSettings(
            accountId,
            deviceId,
            new MlSettingsRequest(
                true,
                PredictionMode.MODEL_OR_BASELINE_HEURISTIC,
                0.6,
                MaintenanceMlBehavior.REDUCE_CONFIDENCE,
                true
            )
        );
    }

    private void stubDevice(UUID deviceId, UUID accountId, String deviceType) {
        when(deviceMetadataClient.metadata(deviceId)).thenReturn(
            new DeviceMetadataClient.DeviceMetadata(deviceId, accountId, null, deviceType, "ACTIVE")
        );
    }

    private void stubTelemetry(UUID deviceId) {
        Instant start = Instant.parse("2026-05-13T00:00:00Z");
        when(
            telemetryClient.readings(
                eq(deviceId),
                eq("activePowerW"),
                any(Instant.class),
                any(Instant.class)
            )
        ).thenReturn(
            new TelemetryChartResponse(
                deviceId,
                "activePowerW",
                List.of(point(start, 100), point(start.plusSeconds(60), 180))
            )
        );
    }

    private void assertLatestPolicyTrace(
        UUID deviceId,
        String policySource,
        String deploymentMode,
        String predictionPath,
        String fallbackReason
    ) {
        assertThat(
            predictionResultRepository.findFirstByDeviceIdOrderByCreatedAtDesc(deviceId)
        ).hasValueSatisfying(prediction -> {
            assertThat(
                prediction.getPolicySource() == null ? "" : prediction.getPolicySource()
            ).isEqualTo(policySource);
            assertThat(
                prediction.getFallbackReason() == null
                    ? ""
                    : prediction.getFallbackReason().wireValue()
            ).isEqualTo(fallbackReason);
            assertThat(prediction.getPredictionJson())
                .contains("\"deploymentMode\":\"" + deploymentMode + "\"")
                .contains("\"predictionPath\":\"" + predictionPath + "\"");
        });
        ResponseEntity<PredictionResponse> response = restTemplate.getForEntity(
            "/analytics/devices/{deviceId}/predictions/latest",
            PredictionResponse.class,
            deviceId
        );
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(
            response.getBody().policySource() == null ? "" : response.getBody().policySource()
        ).isEqualTo(policySource);
        assertThat(response.getBody().deploymentMode()).isEqualTo(deploymentMode);
        assertThat(response.getBody().predictionPath().name()).isEqualTo(predictionPath);
        assertThat(
            response.getBody().fallbackReason() == null
                ? ""
                : response.getBody().fallbackReason().wireValue()
        ).isEqualTo(fallbackReason);
    }

    private MlModelVersion saveModel(UUID accountId, MlModelStatus status) {
        MlModelVersion model = new MlModelVersion();
        model.setId(UUID.randomUUID());
        model.setAccountId(accountId);
        model.setModelKey("account-" + accountId + "-" + model.getId() + "-anomaly");
        model.setVersion(1);
        model.setFamily(MlModelFamily.ANOMALY_DETECTION);
        model.setAlgorithm("gradient_boosted_tree");
        model.setStatus(status);
        model.setFeatureSchemaHash("feature-schema-hash");
        model.setArtifactUri("s3://voltcanary-test/model.bin");
        model.setArtifactManifestUri("s3://voltcanary-test/model-manifest.json");
        model.setArtifactHash("artifact-hash");
        model.setArtifactSizeBytes(1234L);
        model.setCompatibleDeviceTypesJson("[\"washer\"]");
        model.setSupportedMetricsJson("[\"activePowerW\"]");
        model.setEvaluationMetricsJson("{\"auc\":0.93}");
        model.setApprovedBy(UUID.randomUUID());
        model.setApprovedAt(Instant.now());
        model.setCreatedAt(Instant.now());
        return modelVersionRepository.save(model);
    }

    private MlModelVersion saveFailureModel(UUID accountId, MlModelStatus status) {
        MlModelVersion model = saveModel(accountId, status);
        model.setModelKey("account-" + accountId + "-failure");
        model.setFamily(MlModelFamily.FAILURE_PREDICTION);
        model.setAlgorithm("sklearn-logistic-regression-failure-v1");
        model.setSupportedMetricsJson(
            "[\"rollingMean\",\"baselineDeviationRatio\",\"samplingGapSeconds\"]"
        );
        model.setEvaluationMetricsJson(
            "{\"failureHorizonDays\":30,\"failurePrecision\":0.72,\"failureRecall\":0.61,\"labelCoverage\":0.86,\"failurePositiveLabels\":3}"
        );
        return modelVersionRepository.save(model);
    }

    private MlDeploymentPolicy savePolicy(
        UUID accountId,
        UUID deviceId,
        UUID modelVersionId,
        MlDeploymentMode mode,
        boolean fallbackEnabled
    ) {
        MlDeploymentPolicy policy = new MlDeploymentPolicy();
        policy.setId(UUID.randomUUID());
        policy.setAccountId(accountId);
        policy.setScope(MlDeploymentScope.DEVICE);
        policy.setDeviceId(deviceId);
        policy.setModelVersionId(modelVersionId);
        policy.setMode(mode);
        policy.setFallbackEnabled(fallbackEnabled);
        policy.setUpdatedBy(UUID.randomUUID());
        policy.setUpdatedAt(Instant.now());
        return deploymentPolicyRepository.save(policy);
    }

    private MlDeploymentPolicy saveAccountPolicy(
        UUID accountId,
        UUID modelVersionId,
        MlDeploymentMode mode,
        boolean fallbackEnabled
    ) {
        MlDeploymentPolicy policy = new MlDeploymentPolicy();
        policy.setId(UUID.randomUUID());
        policy.setAccountId(accountId);
        policy.setScope(MlDeploymentScope.ACCOUNT);
        policy.setModelVersionId(modelVersionId);
        policy.setMode(mode);
        policy.setFallbackEnabled(fallbackEnabled);
        policy.setUpdatedBy(UUID.randomUUID());
        policy.setUpdatedAt(Instant.now());
        return deploymentPolicyRepository.save(policy);
    }

    private MlDeploymentPolicy saveSystemPolicy(
        UUID modelVersionId,
        MlDeploymentMode mode,
        boolean fallbackEnabled
    ) {
        MlDeploymentPolicy policy = new MlDeploymentPolicy();
        policy.setId(UUID.randomUUID());
        policy.setAccountId(null);
        policy.setScope(MlDeploymentScope.SYSTEM);
        policy.setModelVersionId(modelVersionId);
        policy.setMode(mode);
        policy.setFallbackEnabled(fallbackEnabled);
        policy.setUpdatedBy(UUID.randomUUID());
        policy.setUpdatedAt(Instant.now());
        return deploymentPolicyRepository.save(policy);
    }

    private MlDeploymentPolicy saveDeviceTypePolicy(
        UUID accountId,
        String deviceType,
        UUID modelVersionId,
        MlDeploymentMode mode,
        boolean fallbackEnabled,
        Integer canaryPercent
    ) {
        MlDeploymentPolicy policy = new MlDeploymentPolicy();
        policy.setId(UUID.randomUUID());
        policy.setAccountId(accountId);
        policy.setScope(MlDeploymentScope.DEVICE_TYPE);
        policy.setDeviceType(deviceType);
        policy.setModelVersionId(modelVersionId);
        policy.setMode(mode);
        policy.setCanaryPercent(canaryPercent);
        policy.setFallbackEnabled(fallbackEnabled);
        policy.setUpdatedBy(UUID.randomUUID());
        policy.setUpdatedAt(Instant.now());
        return deploymentPolicyRepository.save(policy);
    }

    private MlInferenceResponse failureModelResponse(
        UUID deviceId,
        String modelVersionId,
        String inputHash
    ) {
        return new MlInferenceResponse(
            deviceId,
            modelVersionId,
            "FAILURE_PREDICTION",
            "failure-model",
            "v1",
            MlRuntimeModelType.TRAINED_FAILURE_PREDICTION,
            "READY",
            MlInferenceStatus.TRAINED_MODEL,
            0.0,
            0.0,
            0.37,
            30,
            FailureRiskBand.MEDIUM,
            MlInferenceRiskLevel.MEDIUM,
            0.91,
            List.of(
                new FailureRiskDriver(
                    "activePowerW_rolling_mean",
                    212.4,
                    0.18,
                    0.42,
                    RiskDriverDirection.INCREASES_RISK
                ),
                new FailureRiskDriver(
                    "voltageV_stddev",
                    2.1,
                    -0.08,
                    -0.16,
                    RiskDriverDirection.DECREASES_RISK
                )
            ),
            0.86,
            Map.of(
                "datasetVersionId",
                "dataset-failure-known-outcomes-v1",
                "start",
                "2026-06-01T00:00:00Z",
                "end",
                "2026-07-01T00:00:00Z",
                "approvalStatus",
                "PASSED"
            ),
            List.of(Map.of("metric", "failureRiskScore", "score", 0.37, "severity", "MEDIUM")),
            List.of("Failure probability is elevated by active power drift."),
            List.of("Inspect washer load and motor temperature."),
            inputHash
        );
    }

    private MlInferenceResponse modelResponse(UUID deviceId, String inputHash) {
        return new MlInferenceResponse(
            deviceId,
            "trained-model",
            "v2",
            MlRuntimeModelType.TRAINED_TABULAR_ANOMALY,
            "READY",
            MlInferenceStatus.TRAINED_MODEL,
            0.2,
            0.1,
            MlInferenceRiskLevel.LOW,
            0.9,
            List.of(Map.of("metric", "activePowerW", "score", 0.2, "severity", "LOW")),
            List.of("Model explanation"),
            List.of("Continue monitoring."),
            inputHash
        );
    }

    private TelemetryChartResponse.Point point(Instant timestamp, double value) {
        return new TelemetryChartResponse.Point(timestamp, value);
    }

    private UUID deviceIdForCanaryBucket(
        UUID accountId,
        UUID modelVersionId,
        int percent,
        boolean included
    ) {
        for (int attempt = 0; attempt < 500; attempt++) {
            UUID deviceId = UUID.randomUUID();
            boolean candidateIncluded = canaryBucket(accountId, deviceId, modelVersionId) < percent;
            if (candidateIncluded == included) {
                return deviceId;
            }
        }
        throw new IllegalStateException("Could not generate canary fixture device");
    }

    private int canaryBucket(UUID accountId, UUID deviceId, UUID modelVersionId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                (accountId + "|" + deviceId + "|" + modelVersionId).getBytes(StandardCharsets.UTF_8)
            );
            int value =
                ((digest[0] & 0xff) << 24) |
                ((digest[1] & 0xff) << 16) |
                ((digest[2] & 0xff) << 8) |
                (digest[3] & 0xff);
            return Math.floorMod(value, 100);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}

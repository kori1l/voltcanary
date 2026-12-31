package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.MlModelFamily;
import com.voltcanary.analytics.domain.MlModelStatus;
import com.voltcanary.analytics.domain.MlModelVersion;
import com.voltcanary.analytics.repository.MlModelVersionRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class MlDemoModelSeeder {

    private static final int INITIAL_DEMO_VERSION = 1;
    private static final int ACCOUNT_KEY_PREFIX_LENGTH = 8;
    private static final java.time.Duration ANOMALY_DEMO_AGE = java.time.Duration.ofMinutes(3);
    private static final java.time.Duration DEGRADATION_DEMO_AGE = java.time.Duration.ofMinutes(2);
    private static final java.time.Duration FORECAST_DEMO_AGE = java.time.Duration.ofMinutes(1);
    private static final Map<String, Object> ANOMALY_DEMO_METRICS = Map.of(
        "precision",
        0.86,
        "recall",
        0.78,
        "f1",
        0.82,
        "trainingRows",
        12480
    );
    private static final Map<String, Object> DEGRADATION_DEMO_METRICS = Map.of(
        "mae",
        0.11,
        "precision",
        0.81,
        "recall",
        0.74,
        "trainingRows",
        9180
    );
    private static final Map<String, Object> FORECAST_DEMO_METRICS = Map.of(
        "mape",
        0.09,
        "rmse",
        0.18,
        "trainingRows",
        20160
    );

    private final MlModelVersionRepository modelVersionRepository;
    private final MlDeploymentAuditWriter auditWriter;
    private final Clock clock;

    public void ensureDemoModels(UUID accountId) {
        if (!modelVersionRepository.findByAccountIdOrderByCreatedAtDesc(accountId).isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        modelVersionRepository.save(
            demoModel(
                accountId,
                "anomaly-baseline",
                INITIAL_DEMO_VERSION,
                MlModelFamily.ANOMALY_DETECTION,
                "baseline-statistical-anomaly-v1",
                MlModelStatus.APPROVED,
                List.of("GENERIC_APPLIANCE", "AIR_CONDITIONER", "FRIDGE"),
                List.of("voltage", "current", "activePowerW", "energyGrowth"),
                ANOMALY_DEMO_METRICS,
                now.minus(ANOMALY_DEMO_AGE)
            )
        );
        modelVersionRepository.save(
            demoModel(
                accountId,
                "degradation-score",
                INITIAL_DEMO_VERSION,
                MlModelFamily.DEGRADATION_SCORING,
                "rolling-degradation-score-v1",
                MlModelStatus.APPROVED,
                List.of("GENERIC_APPLIANCE", "PUMP", "HEATER"),
                List.of("activePowerW", "current", "temperatureC", "runtimeHours"),
                DEGRADATION_DEMO_METRICS,
                now.minus(DEGRADATION_DEMO_AGE)
            )
        );
        modelVersionRepository.save(
            demoModel(
                accountId,
                "energy-forecast",
                INITIAL_DEMO_VERSION,
                MlModelFamily.FORECASTING,
                "seasonal-energy-forecast-v1",
                MlModelStatus.CANDIDATE,
                List.of("GENERIC_APPLIANCE", "FRIDGE", "SERVER_NAS"),
                List.of("activePowerW", "energyDelta", "temperatureC"),
                FORECAST_DEMO_METRICS,
                now.minus(FORECAST_DEMO_AGE)
            )
        );
    }

    private MlModelVersion demoModel(
        UUID accountId,
        String modelKeySuffix,
        int version,
        MlModelFamily family,
        String algorithm,
        MlModelStatus status,
        List<String> compatibleDeviceTypes,
        List<String> supportedMetrics,
        Map<String, Object> evaluationMetrics,
        Instant createdAt
    ) {
        MlModelVersion model = new MlModelVersion();
        model.setId(UUID.randomUUID());
        model.setAccountId(accountId);
        model.setModelKey(
            "demo-" +
                accountId.toString().substring(0, ACCOUNT_KEY_PREFIX_LENGTH) +
                "-" +
                modelKeySuffix
        );
        model.setVersion(version);
        model.setFamily(family);
        model.setAlgorithm(algorithm);
        model.setStatus(status);
        model.setFeatureSchemaHash("sha256:demo-" + modelKeySuffix);
        model.setArtifactUri("artifact://demo/" + modelKeySuffix + "/model.json");
        model.setArtifactManifestUri("artifact://demo/" + modelKeySuffix + "/manifest.json");
        model.setArtifactHash("sha256:demo-artifact-" + modelKeySuffix);
        model.setArtifactSizeBytes(
            (long) auditWriter
                .writeJson(evaluationMetrics)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)
                .length
        );
        model.setCompatibleDeviceTypesJson(auditWriter.writeJson(compatibleDeviceTypes));
        model.setSupportedMetricsJson(auditWriter.writeJson(supportedMetrics));
        model.setEvaluationMetricsJson(auditWriter.writeJson(evaluationMetrics));
        model.setCreatedAt(createdAt);
        return model;
    }
}

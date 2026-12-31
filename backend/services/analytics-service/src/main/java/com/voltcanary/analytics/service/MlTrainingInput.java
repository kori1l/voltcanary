package com.voltcanary.analytics.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.analytics.domain.MlDatasetVersion;
import com.voltcanary.analytics.domain.MlFeatureRow;
import com.voltcanary.analytics.domain.MlFeatureSnapshot;
import com.voltcanary.analytics.domain.MlModelFamily;
import com.voltcanary.analytics.domain.MlTrainingRun;
import com.voltcanary.analytics.ml.FeatureVectorContract;
import com.voltcanary.analytics.ml.MlTrainingMetricRow;
import com.voltcanary.analytics.ml.MlTrainingRequest;
import com.voltcanary.analytics.repository.MlFeatureRowRepository;
import com.voltcanary.analytics.repository.MlFeatureSnapshotRepository;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Reads a feature snapshot and turns its rows into the request of a training run. */
@Component
@RequiredArgsConstructor
public class MlTrainingInput {

    private static final List<String> DEFAULT_FEATURE_FAMILIES = List.of(
        "rolling_stats",
        "baseline_deviation",
        "missing_data",
        "time",
        "device_context"
    );

    private final MlFeatureSnapshotRepository featureSnapshotRepository;
    private final MlFeatureRowRepository featureRowRepository;
    private final ObjectMapper objectMapper;

    MlFeatureSnapshot snapshot(UUID featureSnapshotId) {
        MlFeatureSnapshot featureSnapshot = featureSnapshotRepository
            .findById(featureSnapshotId)
            .orElseThrow(() -> new IllegalStateException("Feature snapshot is missing"));
        if (featureSnapshot.getRowCount() <= 0) {
            throw new IllegalStateException("Feature snapshot has no rows");
        }
        return featureSnapshot;
    }

    List<MlFeatureRow> rows(UUID featureSnapshotId) {
        return featureRowRepository.findByFeatureSnapshotIdOrderByPredictionAtAsc(
            featureSnapshotId
        );
    }

    MlTrainingRequest request(
        MlTrainingRun run,
        MlDatasetVersion datasetVersion,
        List<MlTrainingMetricRow> trainingRows
    ) {
        return new MlTrainingRequest(
            run.getId(),
            idempotencyKey(run),
            "model-" + run.getId(),
            datasetVersion.getId(),
            run.getAccountId(),
            datasetVersion.getSourceType().name(),
            run.getModelFamily().name(),
            run.getAlgorithm(),
            integerOption(run.getHyperparametersJson(), "failureHorizonDays"),
            integerOption(run.getHyperparametersJson(), "minimumPositiveLabels"),
            doubleOption(run.getHyperparametersJson(), "minimumLabelCoverage"),
            mapOption(run.getHyperparametersJson(), "approvalGateProfile"),
            trainingRows
        );
    }

    List<MlTrainingMetricRow> trainingRows(List<MlFeatureRow> featureRows) {
        return featureRows
            .stream()
            .flatMap(row ->
                numericFeatures(row)
                    .entrySet()
                    .stream()
                    .map(entry ->
                        new MlTrainingMetricRow(
                            row.getPredictionAt() == null ? null : row.getPredictionAt().toString(),
                            row.getDeviceId() == null
                                ? stableVirtualDeviceId(row)
                                : row.getDeviceId().toString(),
                            entry.getKey(),
                            entry.getValue(),
                            null,
                            labelFor(row),
                            metadataFor(row)
                        )
                    )
            )
            .toList();
    }

    private Map<String, Object> metadataFor(MlFeatureRow row) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("entityId", row.getEntityId());
        metadata.put("featureRowId", row.getId().toString());
        metadata.put("featureSnapshotId", row.getFeatureSnapshotId().toString());
        metadata.put("deviceType", row.getDeviceType() == null ? "" : row.getDeviceType());
        metadata.put("horizonDays", row.getHorizonDays());
        metadata.put("splitAssignment", row.getSplitAssignment());
        metadata.putAll(labelValues(row));
        return metadata;
    }

    private String labelFor(MlFeatureRow row) {
        Object label = labelValues(row).get("label");
        return label == null ? null : label.toString();
    }

    private Map<String, Double> numericFeatures(MlFeatureRow row) {
        try {
            Map<String, Object> values = objectMapper.readValue(
                row.getFeatureValuesJson(),
                new TypeReference<>() {}
            );
            Map<String, Double> numeric = new LinkedHashMap<>();
            values.forEach((key, value) -> {
                if (value instanceof Number number) {
                    numeric.put(key, number.doubleValue());
                }
            });
            return numeric;
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not parse feature row values", exception);
        }
    }

    private Map<String, Object> labelValues(MlFeatureRow row) {
        if (row.getLabelValuesJson() == null || row.getLabelValuesJson().isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(row.getLabelValuesJson(), new TypeReference<>() {});
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not parse feature row label values", exception);
        }
    }

    Map<String, Object> smokeMetrics(List<MlFeatureRow> featureRows) {
        Map<String, Object> metrics = new LinkedHashMap<>();
        for (MlFeatureRow row : featureRows) {
            Map<String, Double> numeric = numericFeatures(row);
            if (!numeric.isEmpty()) {
                metrics.putAll(numeric);
                break;
            }
        }
        return metrics;
    }

    List<String> supportedMetrics(UUID featureSnapshotId) {
        return rows(featureSnapshotId)
            .stream()
            .flatMap(row -> numericFeatures(row).keySet().stream())
            .distinct()
            .sorted()
            .toList();
    }

    String contractMetadataHash(MlFeatureSnapshot featureSnapshot) {
        String modelFamily =
            featureSnapshot.getModelFamily() == null || featureSnapshot.getModelFamily().isBlank()
                ? MlModelFamily.ANOMALY_DETECTION.name()
                : featureSnapshot.getModelFamily();
        FeatureVectorContract contract = FeatureVectorContract.forConfig(
            modelFamily,
            featureSnapshot.getHorizonDays(),
            featureSnapshot.getFeatureTemplateId(),
            featureSnapshot.getFeatureTemplateVersion(),
            enabledFeatureFamilies(featureSnapshot)
        );
        return FeatureVectorContract.contractMetadataHash(
            featureSnapshot.getFeatureSetVersion(),
            featureSnapshot.getCodeConfigVersion(),
            contract.contractVersion(),
            contract.modelFamily().name(),
            contract.horizonDays(),
            contract.featureTemplateId(),
            contract.featureTemplateVersion(),
            contract.requiredColumns()
        );
    }

    private List<String> enabledFeatureFamilies(MlFeatureSnapshot featureSnapshot) {
        if (
            featureSnapshot.getFeatureConfigJson() == null ||
            featureSnapshot.getFeatureConfigJson().isBlank()
        ) {
            return DEFAULT_FEATURE_FAMILIES;
        }
        Map<String, Object> config = readJson(featureSnapshot.getFeatureConfigJson());
        Object families = config.get("enabledFeatureFamilies");
        if (!(families instanceof List<?> list) || list.isEmpty()) {
            return DEFAULT_FEATURE_FAMILIES;
        }
        return list
            .stream()
            .map(Object::toString)
            .filter(item -> !item.isBlank())
            .toList();
    }

    private Map<String, Object> readJson(String value) {
        try {
            return objectMapper.readValue(value, new TypeReference<>() {});
        } catch (JsonProcessingException exception) {
            return Map.of();
        }
    }

    private String stableVirtualDeviceId(MlFeatureRow row) {
        return UUID.nameUUIDFromBytes(
            row.getEntityId().getBytes(StandardCharsets.UTF_8)
        ).toString();
    }

    private Integer integerOption(String hyperparametersJson, String key) {
        Object value = hyperparameterValue(hyperparametersJson, key);
        return value instanceof Number number ? number.intValue() : null;
    }

    private Double doubleOption(String hyperparametersJson, String key) {
        Object value = hyperparameterValue(hyperparametersJson, key);
        return value instanceof Number number ? number.doubleValue() : null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mapOption(String hyperparametersJson, String key) {
        Object value = hyperparameterValue(hyperparametersJson, key);
        return value instanceof Map<?, ?> ? (Map<String, Object>) value : null;
    }

    private Object hyperparameterValue(String hyperparametersJson, String key) {
        if (hyperparametersJson == null || hyperparametersJson.isBlank()) {
            return null;
        }
        try {
            Map<String, Object> values = objectMapper.readValue(
                hyperparametersJson,
                new TypeReference<>() {}
            );
            return values.get(key);
        } catch (JsonProcessingException exception) {
            return null;
        }
    }

    private String idempotencyKey(MlTrainingRun run) {
        return "ml-training:" + run.getId();
    }
}

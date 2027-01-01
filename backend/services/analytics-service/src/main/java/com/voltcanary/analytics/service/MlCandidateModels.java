package com.voltcanary.analytics.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.analytics.domain.MlDatasetVersion;
import com.voltcanary.analytics.domain.MlFeatureSnapshot;
import com.voltcanary.analytics.domain.MlInferenceStatus;
import com.voltcanary.analytics.domain.MlModelStatus;
import com.voltcanary.analytics.domain.MlModelVersion;
import com.voltcanary.analytics.domain.MlTrainingRun;
import com.voltcanary.analytics.ml.FeatureVectorContract;
import com.voltcanary.analytics.ml.MlTrainingResponse;
import com.voltcanary.analytics.repository.MlModelVersionRepository;
import com.voltcanary.analytics.repository.MlRegistryFence;
import com.voltcanary.analytics.repository.MlTrainingRunRepository;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Registers the model of a successful training run as a candidate. */
@Component
@RequiredArgsConstructor
public class MlCandidateModels {

    private final MlTrainingRunRepository trainingRunRepository;
    private final MlModelVersionRepository modelVersionRepository;
    private final MlRegistryFence registryFence;
    private final MlTrainingInput input;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    String metricsJson(
        MlTrainingRun run,
        MlFeatureSnapshot featureSnapshot,
        MlTrainingResponse trainingResponse,
        int trainingValueCount,
        MlInferenceStatus loadTestStatus
    ) {
        Map<String, Object> metrics = new LinkedHashMap<>(
            trainingResponse.metrics() == null ? Map.of() : trainingResponse.metrics()
        );
        metrics.put("modelFamily", run.getModelFamily().name());
        metrics.put("algorithm", run.getAlgorithm());
        metrics.put("featureSnapshotRows", featureSnapshot.getRowCount());
        metrics.put("featureSetVersion", featureSnapshot.getFeatureSetVersion());
        metrics.put("featureGeneratorVersion", featureSnapshot.getCodeConfigVersion());
        metrics.put("featureTemplateId", featureSnapshot.getFeatureTemplateId());
        metrics.put("featureTemplateVersion", featureSnapshot.getFeatureTemplateVersion());
        metrics.put("featureSnapshotHorizonDays", featureSnapshot.getHorizonDays());
        metrics.put("requiredFeatureContractVersion", FeatureVectorContract.CONTRACT_VERSION);
        metrics.put(
            "requiredFeatureContractMetadataHash",
            input.contractMetadataHash(featureSnapshot)
        );
        metrics.put("requiredFeatureSchemaHash", featureSnapshot.getFeatureSchemaHash());
        metrics.put("requiredFeatureConfigHash", featureSnapshot.getFeatureConfigHash());
        metrics.put("trainingFeatureValues", trainingValueCount);
        metrics.put("rejectedFeatureRows", featureSnapshot.getRejectedRowCount());
        metrics.put("loadTestPredictionStatus", loadTestStatus);
        return writeJson(metrics);
    }

    void register(
        UUID runId,
        MlDatasetVersion datasetVersion,
        MlFeatureSnapshot featureSnapshot,
        String metricsJson,
        MlTrainingResponse trainingResponse,
        UUID modelVersionId
    ) {
        MlTrainingRun run = trainingRunRepository.findById(runId).orElseThrow();
        registryFence.account(run.getAccountId());
        MlModelVersion model = new MlModelVersion();
        model.setId(modelVersionId);
        model.setAccountId(run.getAccountId());
        model.setModelKey(
            "account-" +
                run.getAccountId() +
                "-" +
                run.getModelFamily().name().toLowerCase(Locale.ROOT)
        );
        model.setVersion(
            modelVersionRepository
                .findByModelKeyOrderByVersionDesc(model.getModelKey())
                .stream()
                .mapToInt(MlModelVersion::getVersion)
                .max()
                .orElse(0) + 1
        );
        model.setFamily(run.getModelFamily());
        model.setAlgorithm(run.getAlgorithm());
        model.setStatus(MlModelStatus.CANDIDATE);
        model.setTrainingRunId(run.getId());
        model.setDatasetVersionId(datasetVersion.getId());
        model.setFeatureSnapshotId(featureSnapshot.getId());
        model.setFeatureSchemaHash(featureSnapshot.getFeatureSchemaHash());
        model.setArtifactUri(trainingResponse.artifactUri());
        model.setArtifactManifestUri(trainingResponse.manifestUri());
        model.setArtifactHash(trainingResponse.artifactHash());
        model.setArtifactSizeBytes(trainingResponse.artifactSizeBytes());
        model.setCompatibleDeviceTypesJson(writeJson(List.of()));
        model.setSupportedMetricsJson(writeJson(input.supportedMetrics(featureSnapshot.getId())));
        model.setEvaluationMetricsJson(metricsJson);
        model.setCreatedAt(clock.instant());
        modelVersionRepository.save(model);
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize training metrics", exception);
        }
    }
}

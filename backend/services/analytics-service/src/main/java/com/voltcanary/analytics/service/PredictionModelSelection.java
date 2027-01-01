package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.MlDeploymentMode;
import com.voltcanary.analytics.domain.PredictionFallbackReason;
import com.voltcanary.analytics.domain.PredictionMode;
import com.voltcanary.analytics.dto.MlModelVersionDto;
import com.voltcanary.analytics.ml.FeatureVectorContract;
import com.voltcanary.analytics.ml.MlInferenceModelPreference;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Chooses the model for a device from its deployment policy and describes what it requires. */
@Component
@RequiredArgsConstructor
public class PredictionModelSelection {

    /** @param incompatibility NONE when the model fits the device or no model is deployed */
    public record Selection(
        MlInferenceModelPreference preference,
        boolean canaryIncluded,
        PredictionFallbackReason incompatibility
    ) {}

    private final MlModelRegistryService registry;
    private final AnalyticsMlRuntimeDecisionService decisions;

    public Selection select(
        UUID deviceId,
        AnalyticsResourceContext.Context context,
        String metric
    ) {
        var settings = context.settings();
        var policy = context.policy();
        UUID accountId = context.accountId();
        String deviceType = context.deviceType();
        boolean allowBaseline =
            settings.predictionMode() == PredictionMode.MODEL_OR_BASELINE_HEURISTIC &&
            policy.fallbackEnabled();
        var preferenceBuilder = MlInferenceModelPreference.builder();
        preferenceBuilder.allowBaselineHeuristic(allowBaseline);
        preferenceBuilder.predictionMode(settings.predictionMode().name());
        preferenceBuilder.deploymentMode(policy.mode().name());
        preferenceBuilder.policySource(
            policy.policySource() == null ? "" : policy.policySource().name()
        );
        preferenceBuilder.policyId(policy.policyId() == null ? "" : policy.policyId().toString());
        preferenceBuilder.modelVersionId(
            policy.modelVersionId() == null ? "" : policy.modelVersionId().toString()
        );
        preferenceBuilder.resolvedDeviceType(blankToEmpty(deviceType));
        preferenceBuilder.canaryPercent(policy.canaryPercent());
        boolean canaryIncluded =
            policy.mode() != MlDeploymentMode.CANARY ||
            decisions.canaryIncluded(
                accountId,
                deviceId,
                policy.modelVersionId(),
                policy.canaryPercent()
            );
        preferenceBuilder.canaryIncluded(canaryIncluded);
        var incompatibility = PredictionFallbackReason.NONE;
        if (accountId != null && policy.modelVersionId() != null) {
            MlModelVersionDto model = registry.getModel(accountId, policy.modelVersionId());
            describe(model, preferenceBuilder);
            incompatibility = decisions.compatibilityFallbackReason(model, deviceType, metric);
        }
        return new Selection(preferenceBuilder.build(), canaryIncluded, incompatibility);
    }

    private void describe(
        MlModelVersionDto model,
        MlInferenceModelPreference.MlInferenceModelPreferenceBuilder preferenceBuilder
    ) {
        Map<String, Object> modelMetrics = model.evaluationMetrics();
        preferenceBuilder.requiredFeatureSchemaHash(
            model.featureSchemaHash() == null ? "" : model.featureSchemaHash()
        );
        preferenceBuilder.requiredFeatureContractVersion(
            string(modelMetrics.get("requiredFeatureContractVersion")).isBlank()
                ? FeatureVectorContract.CONTRACT_VERSION
                : string(modelMetrics.get("requiredFeatureContractVersion"))
        );
        preferenceBuilder.requiredFeatureContractMetadataHash(
            string(modelMetrics.get("requiredFeatureContractMetadataHash"))
        );
        preferenceBuilder.requiredFeatureSetVersion(string(modelMetrics.get("featureSetVersion")));
        preferenceBuilder.requiredFeatureGeneratorVersion(
            string(modelMetrics.get("featureGeneratorVersion"))
        );
        preferenceBuilder.requiredFeatureTemplateId(string(modelMetrics.get("featureTemplateId")));
        preferenceBuilder.requiredFeatureTemplateVersion(
            string(modelMetrics.get("featureTemplateVersion"))
        );
        preferenceBuilder.requiredHorizonDays(
            optionalInteger(modelMetrics.get("featureSnapshotHorizonDays"))
        );
        preferenceBuilder.requiredFeatureConfigHash(
            string(modelMetrics.get("requiredFeatureConfigHash"))
        );
        preferenceBuilder.modelFamily(model.family() == null ? "" : model.family().name());
        preferenceBuilder.modelVersion(Integer.toString(model.version()));
        preferenceBuilder.modelStatus(model.status() == null ? "" : model.status().name());
        preferenceBuilder.modelType(decisions.runtimeModelType(model));
        preferenceBuilder.artifactUri(model.artifactUri() == null ? "" : model.artifactUri());
        preferenceBuilder.manifestUri(
            model.artifactManifestUri() == null ? "" : model.artifactManifestUri()
        );
        preferenceBuilder.artifactHash(model.artifactHash() == null ? "" : model.artifactHash());
        preferenceBuilder.artifactSizeBytes(
            model.artifactSizeBytes() == null ? 0L : model.artifactSizeBytes()
        );
    }

    private String string(Object value) {
        return value == null ? "" : value.toString();
    }

    private Integer optionalInteger(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null || value.toString().isBlank()) {
            return null;
        }
        return Integer.valueOf(value.toString());
    }

    private String blankToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}

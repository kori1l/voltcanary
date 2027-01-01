package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.MlDeploymentMode;
import com.voltcanary.analytics.domain.MlModelStatus;
import com.voltcanary.analytics.domain.MlModelVersion;
import com.voltcanary.analytics.repository.MlDeploymentPolicyRepository;
import com.voltcanary.analytics.repository.PredictionResultRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Finds the deployment policies and prediction results that refer to a model. */
@Component
@RequiredArgsConstructor
public class MlModelDependencies {

    private final MlDeploymentPolicyRepository policyRepository;
    private final PredictionResultRepository predictionResultRepository;

    long predictionReferences(UUID modelVersionId) {
        return predictionResultRepository.countByModelId(modelVersionId);
    }

    List<Map<String, Object>> of(MlModelVersion model) {
        List<Map<String, Object>> policies = activePolicies(model.getId());
        long predictionReferences = predictionReferences(model.getId());
        List<Map<String, Object>> dependencies = new ArrayList<>(policies);
        if (model.getStatus() == MlModelStatus.ACTIVE && policies.isEmpty()) {
            dependencies.add(
                dependency(
                    "modelVersion",
                    model.getId(),
                    Map.of("status", model.getStatus().name())
                )
            );
        }
        dependencies.add(
            dependency("predictionResults", model.getId(), Map.of("count", predictionReferences))
        );
        return dependencies;
    }

    List<Map<String, Object>> activePolicies(UUID modelVersionId) {
        return policyRepository
            .findByModelVersionIdAndDeletedAtIsNull(modelVersionId)
            .stream()
            .filter(policy -> policy.getMode() != MlDeploymentMode.DISABLED)
            .map(policy ->
                dependency(
                    "deploymentPolicy",
                    policy.getId(),
                    Map.of("scope", policy.getScope().name(), "mode", policy.getMode().name())
                )
            )
            .toList();
    }

    static Map<String, Object> dependency(String type, UUID id, Map<String, ?> details) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("type", type);
        value.put("id", id == null ? "" : id.toString());
        value.put("details", details);
        return value;
    }
}

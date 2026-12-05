package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.MlDeploymentScope;
import com.voltcanary.analytics.domain.MlLifecycleAction;
import com.voltcanary.analytics.domain.MlLifecycleFilter;
import com.voltcanary.analytics.dto.MlDeploymentPolicyDto;
import com.voltcanary.analytics.dto.MlDeploymentPolicyRequest;
import com.voltcanary.analytics.dto.MlLifecycleActionRequest;
import com.voltcanary.analytics.dto.MlLifecycleImpactResponse;
import com.voltcanary.analytics.dto.MlModelStatusRequest;
import com.voltcanary.analytics.dto.MlModelVersionDto;
import com.voltcanary.analytics.dto.MlResolvedDeploymentPolicyResponse;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class MlModelRegistryService {

    private final MlModelQueryService modelQueryService;
    private final MlModelLifecycleService modelLifecycleService;
    private final MlDeploymentPolicyService deploymentPolicyService;
    private final MlDeploymentPolicyResolver deploymentPolicyResolver;

    public List<MlModelVersionDto> listModels(UUID accountId) {
        return modelQueryService.listModels(accountId);
    }

    public List<MlModelVersionDto> listModels(UUID accountId, MlLifecycleFilter statusFilter) {
        return modelQueryService.listModels(accountId, statusFilter);
    }

    public MlModelVersionDto getModel(UUID accountId, UUID modelVersionId) {
        return modelQueryService.getModel(accountId, modelVersionId);
    }

    public MlLifecycleImpactResponse modelImpact(
        UUID accountId,
        UUID modelVersionId,
        MlLifecycleAction action
    ) {
        return modelLifecycleService.modelImpact(accountId, modelVersionId, action);
    }

    public MlModelVersionDto deleteModel(
        UUID accountId,
        UUID actorId,
        UUID modelVersionId,
        MlLifecycleActionRequest request
    ) {
        return modelLifecycleService.deleteModel(accountId, actorId, modelVersionId, request);
    }

    public MlModelVersionDto approve(
        UUID accountId,
        UUID actorId,
        UUID modelVersionId,
        MlModelStatusRequest request
    ) {
        return modelLifecycleService.approve(accountId, actorId, modelVersionId, request);
    }

    public MlModelVersionDto reject(
        UUID accountId,
        UUID actorId,
        UUID modelVersionId,
        MlModelStatusRequest request
    ) {
        return modelLifecycleService.reject(accountId, actorId, modelVersionId, request);
    }

    public MlModelVersionDto archive(
        UUID accountId,
        UUID actorId,
        UUID modelVersionId,
        MlModelStatusRequest request
    ) {
        return modelLifecycleService.archive(accountId, actorId, modelVersionId, request);
    }

    public MlDeploymentPolicyDto disablePolicy(
        UUID accountId,
        UUID actorId,
        UUID policyId,
        MlLifecycleActionRequest request
    ) {
        return deploymentPolicyService.disablePolicy(accountId, actorId, policyId, request);
    }

    public MlDeploymentPolicyDto deletePolicy(
        UUID accountId,
        UUID actorId,
        UUID policyId,
        MlLifecycleActionRequest request
    ) {
        return deploymentPolicyService.deletePolicy(accountId, actorId, policyId, request);
    }

    public MlLifecycleImpactResponse policyImpact(
        UUID accountId,
        UUID policyId,
        MlLifecycleAction action
    ) {
        return deploymentPolicyService.policyImpact(accountId, policyId, action);
    }

    public MlDeploymentPolicyDto upsertPolicy(
        UUID accountId,
        UUID actorId,
        MlDeploymentPolicyRequest request
    ) {
        return deploymentPolicyService.upsertPolicy(accountId, actorId, request);
    }

    public MlDeploymentPolicyDto rollbackPolicy(
        UUID accountId,
        UUID actorId,
        MlDeploymentScope scope,
        UUID deviceId,
        String deviceType,
        String reason
    ) {
        return deploymentPolicyService.rollbackPolicy(
            accountId,
            actorId,
            scope,
            deviceId,
            deviceType,
            reason
        );
    }

    public MlResolvedDeploymentPolicyResponse resolvePolicy(
        UUID accountId,
        UUID deviceId,
        String deviceType
    ) {
        return deploymentPolicyResolver.resolvePolicy(accountId, deviceId, deviceType);
    }

    public List<MlDeploymentPolicyDto> listPolicies(UUID accountId) {
        return deploymentPolicyService.listPolicies(accountId);
    }

    public List<MlDeploymentPolicyDto> listPolicies(
        UUID accountId,
        MlLifecycleFilter statusFilter
    ) {
        return deploymentPolicyService.listPolicies(accountId, statusFilter);
    }
}

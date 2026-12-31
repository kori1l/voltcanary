package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.AnalyticsFailure;
import com.voltcanary.analytics.domain.MlLifecycleAction;
import com.voltcanary.analytics.domain.MlModelStatus;
import com.voltcanary.analytics.domain.MlModelVersion;
import com.voltcanary.analytics.dto.MlLifecycleActionRequest;
import com.voltcanary.analytics.dto.MlLifecycleImpactResponse;
import com.voltcanary.analytics.dto.MlModelStatusRequest;
import com.voltcanary.analytics.dto.MlModelVersionDto;
import com.voltcanary.analytics.repository.ManagedRows;
import com.voltcanary.analytics.repository.MlModelVersionRepository;
import com.voltcanary.analytics.repository.MlRegistryFence;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class MlModelLifecycleService {

    private final MlRegistryFence fence;
    private final ManagedRows rows;
    private final MlModelVersionRepository modelVersionRepository;
    private final MlModelDependencies references;
    private final MlModelApprovalGateVerifier approvalGateVerifier;
    private final MlDeploymentAuditWriter auditWriter;
    private final MlModelRegistryResponseMapper mapper;
    private final Clock clock;

    @Transactional(readOnly = true)
    public MlLifecycleImpactResponse modelImpact(
        UUID accountId,
        UUID modelVersionId,
        MlLifecycleAction action
    ) {
        MlModelVersion model = findOwnedModel(accountId, modelVersionId);
        MlLifecycleAction effectiveAction = MlLifecycleAction.orDefault(action);
        List<Map<String, Object>> dependencies = references.of(model);
        boolean blocked =
            effectiveAction == MlLifecycleAction.DELETE &&
            (model.getStatus() == MlModelStatus.ACTIVE ||
                dependencies
                    .stream()
                    .anyMatch(
                        dependency ->
                            !"predictionResults".equals(dependency.get("type")) ||
                            predictionCount(dependency) > 0
                    ));
        String message = blocked
            ? "Model has runtime or prediction references and should be archived instead of deleted"
            : "Model action is allowed when submitted with an audit reason";
        return new MlLifecycleImpactResponse(effectiveAction, blocked, message, dependencies);
    }

    @Transactional
    public MlModelVersionDto deleteModel(
        UUID accountId,
        UUID actorId,
        UUID modelVersionId,
        MlLifecycleActionRequest request
    ) {
        fence.account(accountId);
        MlModelVersion model = findOwnedModel(accountId, modelVersionId);
        String reason = requiredReason(request);
        List<Map<String, Object>> dependencies = references.activePolicies(modelVersionId);
        if (model.getStatus() == MlModelStatus.ACTIVE || !dependencies.isEmpty()) {
            throw new MlLifecycleConflictException(
                "MODEL_POLICY_REFERENCED",
                "Model is active or referenced by deployment policies",
                dependencies.isEmpty()
                    ? List.of(
                          MlModelDependencies.dependency(
                              "modelVersion",
                              model.getId(),
                              Map.of("status", model.getStatus().name())
                          )
                      )
                    : dependencies
            );
        }
        long predictionReferences = references.predictionReferences(modelVersionId);
        if (predictionReferences > 0) {
            throw new MlLifecycleConflictException(
                "MODEL_PREDICTION_REFERENCED",
                "Model has historical prediction references and must be archived instead of deleted",
                MlModelDependencies.dependency(
                    "predictionResults",
                    model.getId(),
                    Map.of("count", predictionReferences)
                )
            );
        }
        if (
            model.getStatus() != MlModelStatus.CANDIDATE &&
            model.getStatus() != MlModelStatus.REJECTED
        ) {
            throw new ApplicationFailure(
                AnalyticsFailure.DELETION_NOT_ALLOWED,
                "Only unreferenced candidate or rejected models can be deleted"
            );
        }
        model.setStatus(MlModelStatus.DELETED);
        stampLifecycle(model, actorId, reason);
        modelVersionRepository.save(model);
        auditWriter.audit(
            accountId,
            actorId,
            model.getId(),
            null,
            "MODEL_DELETED",
            Map.of("reason", reason)
        );
        log.info(
            "mlModelDeleted modelVersionId={} accountId={} actorId={} reason={}",
            model.getId(),
            accountId,
            actorId,
            reason
        );
        return mapper.modelResponse(model);
    }

    @Transactional
    public MlModelVersionDto approve(
        UUID accountId,
        UUID actorId,
        UUID modelVersionId,
        MlModelStatusRequest request
    ) {
        fence.account(accountId);
        MlModelVersion model = findOwnedModel(accountId, modelVersionId);
        if (
            model.getStatus() != MlModelStatus.CANDIDATE &&
            model.getStatus() != MlModelStatus.REJECTED
        ) {
            throw new ApplicationFailure(
                AnalyticsFailure.MODEL_STATE_INVALID,
                "Only candidate or rejected models can be approved"
            );
        }
        approvalGateVerifier.verify(model);
        model.setStatus(MlModelStatus.APPROVED);
        model.setApprovedBy(actorId);
        model.setApprovedAt(clock.instant());
        modelVersionRepository.save(model);
        auditWriter.audit(
            accountId,
            actorId,
            model.getId(),
            null,
            "MODEL_APPROVED",
            Map.of("reason", reason(request))
        );
        log.info(
            "mlModelPromoted modelVersionId={} accountId={} actorId={} status={} reason={}",
            model.getId(),
            accountId,
            actorId,
            model.getStatus(),
            reason(request)
        );
        return mapper.modelResponse(model);
    }

    @Transactional
    public MlModelVersionDto reject(
        UUID accountId,
        UUID actorId,
        UUID modelVersionId,
        MlModelStatusRequest request
    ) {
        fence.account(accountId);
        MlModelVersion model = findOwnedModel(accountId, modelVersionId);
        if (
            model.getStatus() == MlModelStatus.ACTIVE ||
            !references.activePolicies(model.getId()).isEmpty()
        ) {
            throw new ApplicationFailure(
                AnalyticsFailure.MODEL_STATE_INVALID,
                "Active models must be rolled back before rejection"
            );
        }
        model.setStatus(MlModelStatus.REJECTED);
        modelVersionRepository.save(model);
        auditWriter.audit(
            accountId,
            actorId,
            model.getId(),
            null,
            "MODEL_REJECTED",
            Map.of("reason", reason(request))
        );
        log.info(
            "mlModelRejected modelVersionId={} accountId={} actorId={} reason={}",
            model.getId(),
            accountId,
            actorId,
            reason(request)
        );
        return mapper.modelResponse(model);
    }

    @Transactional
    public MlModelVersionDto archive(
        UUID accountId,
        UUID actorId,
        UUID modelVersionId,
        MlModelStatusRequest request
    ) {
        fence.account(accountId);
        MlModelVersion model = findOwnedModel(accountId, modelVersionId);
        if (
            model.getStatus() == MlModelStatus.ACTIVE ||
            !references.activePolicies(model.getId()).isEmpty()
        ) {
            throw new ApplicationFailure(
                AnalyticsFailure.MODEL_STATE_INVALID,
                "Active models must be rolled back before archive"
            );
        }
        model.setStatus(MlModelStatus.ARCHIVED);
        stampLifecycle(model, actorId, reason(request));
        modelVersionRepository.save(model);
        auditWriter.audit(
            accountId,
            actorId,
            model.getId(),
            null,
            "MODEL_ARCHIVED",
            Map.of("reason", reason(request))
        );
        log.info(
            "mlModelArchived modelVersionId={} accountId={} actorId={} reason={}",
            model.getId(),
            accountId,
            actorId,
            reason(request)
        );
        return mapper.modelResponse(model);
    }

    private MlModelVersion findOwnedModel(UUID accountId, UUID modelVersionId) {
        MlModelVersion model = modelVersionRepository
            .findById(modelVersionId)
            .orElseThrow(() ->
                new ApplicationFailure(
                    AnalyticsFailure.MODEL_NOT_FOUND,
                    "ML model version not found"
                )
            );
        rows.reload(model);
        if (!accountId.equals(model.getAccountId())) {
            throw new ApplicationFailure(
                AnalyticsFailure.MODEL_NOT_FOUND,
                "ML model version not found"
            );
        }
        return model;
    }

    private long predictionCount(Map<String, Object> dependency) {
        Object details = dependency.get("details");
        if (!(details instanceof Map<?, ?> values)) {
            return 0;
        }
        Object count = values.get("count");
        return count instanceof Number number ? number.longValue() : 0;
    }

    private String reason(MlModelStatusRequest request) {
        return request == null ? "" : reason(request.reason());
    }

    private String reason(String value) {
        return value == null ? "" : value;
    }

    private String requiredReason(MlLifecycleActionRequest request) {
        String value = request == null ? null : request.reason();
        if (value == null || value.isBlank()) {
            throw new ApplicationFailure(
                AnalyticsFailure.LIFECYCLE_REASON_REQUIRED,
                "Lifecycle reason is required"
            );
        }
        return value.trim();
    }

    private void stampLifecycle(MlModelVersion model, UUID actorId, String reason) {
        model.setLifecycleActorId(actorId);
        model.setLifecycleAt(clock.instant());
        model.setLifecycleReason(reason);
    }
}

package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.audit.AuditLogger;
import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.dto.ActionExecutionResponse;
import com.voltcanary.aiagent.dto.AgentActionResponse;
import com.voltcanary.aiagent.dto.ExecutePlanResponse;
import com.voltcanary.aiagent.dto.PlanResponse;
import com.voltcanary.aiagent.dto.PlanResponseExecutionStatus;
import com.voltcanary.aiagent.exception.ModelPlanningFailedException;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.PlanningFailure;
import com.voltcanary.aiagent.model.PlanningStatus;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.common.web.UsageDenied;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class AiAgentOrchestrator {

    private static final int RECONCILABLE_ACTION_COUNT = 1;

    private final CreationTaskPlanning planning;
    private final PlanStore planStore;
    private final ToolExecutor toolExecutor;
    private final AuditLogger auditLogger;
    private final AuthorizedPlanningContext contexts;
    private final CreationReconciliation reconciliation;
    private final PlanClarifications clarifications;
    private final CommercialClient commercial;
    private final Clock clock;
    private final DashboardReviewHistory reviews;

    public AiAgentOrchestrator(
        CreationTaskPlanning planning,
        PlanStore planStore,
        ToolExecutor toolExecutor,
        AuditLogger auditLogger,
        AuthorizedPlanningContext contexts,
        CreationReconciliation reconciliation,
        PlanClarifications clarifications,
        CommercialClient commercial,
        Clock clock
    ) {
        this.clock = clock;
        this.planning = planning;
        this.planStore = planStore;
        this.toolExecutor = toolExecutor;
        this.auditLogger = auditLogger;
        this.contexts = contexts;
        this.reconciliation = reconciliation;
        this.clarifications = clarifications;
        this.commercial = commercial;
        this.reviews = new DashboardReviewHistory(planStore, contexts);
    }

    public PlanResponse createPlan(
        AuthenticatedUser user,
        String message,
        Map<String, Object> context,
        UUID providerId,
        UUID modelConfigId,
        String authorization
    ) {
        return createPlan(user, message, context, providerId, modelConfigId, authorization, null);
    }

    public PlanResponse createPlan(
        AuthenticatedUser user,
        String message,
        Map<String, Object> context,
        UUID providerId,
        UUID modelConfigId,
        String authorization,
        java.util.function.Consumer<String> confirmedName
    ) {
        var prepared =
            confirmedName == null
                ? planning.prepare(user, message, context, providerId, modelConfigId, authorization)
                : planning.prepare(
                      user,
                      message,
                      context,
                      providerId,
                      modelConfigId,
                      authorization,
                      null,
                      confirmedName
                  );
        AgentPlan plan = prepared.plan();
        var saved = planStore.save(
            plan,
            clarifications.remember(
                prepared.context(),
                plan,
                context,
                PlanClarifications.INITIAL_ROUND,
                null,
                List.of()
            )
        );
        recordReview(saved);
        auditLogger.record(
            user,
            "PLAN_CREATED",
            plan.id(),
            null,
            Map.of("actionCount", plan.actions().size())
        );
        return toResponse(saved);
    }

    public PlanResponse clarify(
        AuthenticatedUser user,
        UUID parentId,
        String answer,
        String authorization
    ) {
        return clarify(user, parentId, answer, authorization, Map.of(), null);
    }

    public PlanResponse clarify(
        AuthenticatedUser user,
        UUID parentId,
        String answer,
        String authorization,
        Map<String, Object> working,
        java.util.function.Consumer<String> confirmedName
    ) {
        var continuation = clarifications.prepare(user, parentId, answer, authorization);
        var parent = continuation.parent().plan();
        var input = new LinkedHashMap<>(continuation.input());
        input.putAll(working);
        java.util.function.Function<AgentPlan, CreationTaskPlanning.PreparedTask> restore = draft ->
            reviews.restore(draft, continuation.parent(), authorization);
        var prepared =
            confirmedName == null
                ? planning.prepare(
                      user,
                      continuation.message(),
                      input,
                      parent.providerId(),
                      parent.modelConfigId(),
                      authorization,
                      restore
                  )
                : planning.prepare(
                      user,
                      continuation.message(),
                      input,
                      parent.providerId(),
                      parent.modelConfigId(),
                      authorization,
                      restore,
                      confirmedName
                  );
        if (
            PlanningFailure.fromNotes(prepared.plan().safetyNotes())
                .filter(value -> value != PlanningFailure.PREPARATION_FAILED)
                .isPresent()
        ) {
            throw new ModelPlanningFailedException(
                prepared.plan().safetyNotes().contains(PlanningFailure.MODEL_OUTPUT_LIMIT.name())
            );
        }
        var current = planStore.find(parentId, prepared.context().scope());
        if (
            !List.of(ReviewedPlanStatus.READY, ReviewedPlanStatus.NEEDS_INPUT).contains(
                current.status()
            )
        ) {
            throw AiAgentFailure.PARENT_PLAN_CHANGED.because(
                "Parent task changed; check its current status"
            );
        }
        var saved = planStore.save(
            prepared.plan(),
            clarifications.remember(
                prepared.context(),
                prepared.plan(),
                input,
                continuation.round(),
                parentId,
                continuation.answers()
            )
        );
        recordReview(saved);
        auditLogger.record(
            user,
            "PLAN_CLARIFIED",
            saved.plan().id(),
            null,
            Map.of("parentPlanId", parentId.toString(), "round", continuation.round())
        );
        return toResponse(saved);
    }

    public PlanResponse getPlan(AuthenticatedUser user, UUID planId, String authorization) {
        var scope = contexts.scope(user, authorization);
        var saved = planStore.find(planId, scope);
        contexts.revalidate(saved.refs(), authorization);
        contexts.revalidateCreatedDevices(saved.execution(), authorization);
        return toResponse(saved);
    }

    public ExecutePlanResponse execute(
        AuthenticatedUser user,
        UUID planId,
        boolean confirmed,
        String authorization,
        Integer expectedVersion,
        String digest
    ) {
        var scope = contexts.scope(user, authorization);
        var saved = planStore.find(planId, scope);
        AgentPlan plan = saved.plan();
        contexts.revalidate(saved.refs(), authorization);
        contexts.revalidateCreatedDevices(saved.execution(), authorization);
        boolean needsConfirmation = plan
            .actions()
            .stream()
            .anyMatch(AgentAction::requiresConfirmation);
        if (needsConfirmation && !confirmed) {
            auditLogger.record(
                user,
                "EXECUTION_REQUIRES_CONFIRMATION",
                plan.id(),
                null,
                Map.of("confirmed", false)
            );
            throw AiAgentFailure.CONFIRMATION_REQUIRED.because(
                "Confirmation is required for mutating actions"
            );
        }
        UUID batch =
            saved.status() == ReviewedPlanStatus.READY &&
            confirmed &&
            (expectedVersion == null || expectedVersion == saved.version()) &&
            (digest == null || digest.equals(saved.digest()))
                ? ReviewedDeviceBatch.reserve(commercial, scope.accountId(), plan, saved.digest())
                : null;
        boolean claimed = planStore.claim(saved, scope, expectedVersion, digest);
        boolean recovering =
            !claimed &&
            saved.status() == ReviewedPlanStatus.UNKNOWN &&
            plan.actions().size() == RECONCILABLE_ACTION_COUNT &&
            reconciliation.supports(plan.actions().getFirst());
        boolean nativeInspectionOnly =
            recovering &&
            java.util.Set.of(
                com.voltcanary.aiagent.model.AgentTool.CREATE_NATIVE_TABLE,
                com.voltcanary.aiagent.model.AgentTool.UPDATE_VEHICLE_MONITORING
            ).contains(plan.actions().getFirst().tool()) &&
            !saved.expiresAt().isAfter(clock.instant());
        boolean group = DeviceGroup.matches(plan);
        boolean resuming =
            !claimed && confirmed && DeviceGroup.resumable(plan, saved.status());
        if (recovering || resuming) claimed = nativeInspectionOnly
            ? planStore.claimNativeReceiptInspection(saved, scope)
            : planStore.claimReconciliation(saved, scope);
        if (!claimed) {
            var current = planStore.find(planId, scope);
            return current.execution() != null
                ? current.execution()
                : new ExecutePlanResponse(
                      planId,
                      current.status(),
                      planStore.actionResults(current.plan())
                  );
        }
        ReviewedDeviceBatch.bind(batch);
        try {
            if (confirmed && !nativeInspectionOnly) planStore.recordConfirmation(saved, scope);

            Map<String, Object> outputs = new LinkedHashMap<>();
            List<ActionExecutionResponse> results = new ArrayList<>();
            Map<UUID, ActionExecutionResponse> recorded = new LinkedHashMap<>();
            if (resuming) planStore
                .actionResults(plan)
                .forEach(row -> recorded.put(row.actionId(), row));
            boolean halted = false;
            auditLogger.record(
                user,
                "PLAN_EXECUTION_STARTED",
                plan.id(),
                null,
                Map.of("confirmed", confirmed)
            );
            for (AgentAction action : plan.actions()) {
                var previous = recorded.getOrDefault(action.id(), notDispatched(action));
                if (halted || previous.status() == ActionExecutionStatus.SUCCESS) {
                    results.add(previous);
                    continue;
                }
                try (
                    var trace = com.voltcanary.aiagent.trace.AssistantTrace.start(
                        recovering || resuming ? "RECONCILIATION" : "TOOL_EXECUTION",
                        Map.of(
                            "reviewId",
                            plan.id(),
                            "actionId",
                            action.id(),
                            "tool",
                            action.tool().name()
                        )
                    )
                ) {
                    if (resuming) planStore.actionRetried(saved, scope, action);
                    else planStore.actionStarted(saved, scope, action);
                    auditLogger.record(
                        user,
                        "ACTION_EXECUTION_STARTED",
                        plan.id(),
                        action.id(),
                        Map.of("tool", action.tool().name())
                    );
                    String key = PlanStore.actionKey(scope, planId, saved.version(), action.id());
                    ActionExecutionResponse result;
                    if (resuming) result = reconciliation.resumeRow(
                        action,
                        previous.status(),
                        authorization,
                        user.userId(),
                        key
                    );
                    else if (recovering) result = reconciliation.reconcile(
                        action,
                        authorization,
                        user.userId(),
                        outputs,
                        key,
                        nativeInspectionOnly
                    );
                    else result = toolExecutor.execute(
                        action,
                        authorization,
                        user.userId(),
                        outputs,
                        key
                    );
                    planStore.actionFinished(saved, scope, result);
                    results.add(result);
                    Map<String, Object> auditDetails = new LinkedHashMap<>();
                    auditDetails.put("tool", action.tool().name());
                    auditDetails.put("error", result.error());
                    auditLogger.record(
                        user,
                        "ACTION_EXECUTION_" + result.status(),
                        plan.id(),
                        action.id(),
                        auditDetails
                    );
                    if (result.status() != ActionExecutionStatus.SUCCESS) {
                        trace.failure(
                            "ACTION_" + result.status(),
                            Map.of("result", result.result() == null ? Map.of() : result.result())
                        );
                        if (!group) break;
                        // Later rows wait while the outcome of this owner write is uncertain.
                        halted = result.status() == ActionExecutionStatus.UNKNOWN;
                        continue;
                    }
                    trace.success(
                        Map.of("result", result.result() == null ? Map.of() : result.result())
                    );
                }
            }
            boolean unknown = results
                .stream()
                .anyMatch(result -> result.status() == ActionExecutionStatus.UNKNOWN);
            boolean failed = results
                .stream()
                .anyMatch(result -> result.status() == ActionExecutionStatus.FAILED);
            boolean succeeded = results
                .stream()
                .anyMatch(result -> result.status() == ActionExecutionStatus.SUCCESS);
            ReviewedPlanStatus status = ReviewedPlanStatus.SUCCESS;
            if (unknown) status = ReviewedPlanStatus.UNKNOWN;
            else if (failed) status = succeeded
                ? ReviewedPlanStatus.PARTIAL_SUCCESS
                : ReviewedPlanStatus.FAILED;
            auditLogger.record(
                user,
                "PLAN_EXECUTION_" + status,
                plan.id(),
                null,
                Map.of("actionCount", results.size())
            );
            var response = new ExecutePlanResponse(plan.id(), status, results);
            planStore.finish(saved, scope, response);
            return response;
        } finally {
            ReviewedDeviceBatch.bind(null);
            if (batch != null) {
                try {
                    commercial.settle(
                        new Commercial.Settlement(
                            scope.accountId(),
                            batch,
                            Commercial.Outcome.SUCCESS,
                            null,
                            null,
                            null
                        )
                    );
                } catch (UsageDenied ignored) {
                    // Expiry reconciles owner receipts after a lost settlement response.
                }
            }
        }
    }

    private static ActionExecutionResponse notDispatched(AgentAction action) {
        return new ActionExecutionResponse(
            action.id(),
            action.tool().name(),
            ActionExecutionStatus.READY,
            Map.of(),
            null
        );
    }

    private void recordReview(PlanStore.Stored saved) {
        com.voltcanary.aiagent.trace.AssistantTrace.event(
            "REVIEW",
            "SUCCEEDED",
            null,
            Map.of(
                "reviewId",
                saved.plan().id(),
                "digest",
                saved.digest(),
                "version",
                saved.version(),
                "status",
                saved.status()
            )
        );
    }

    private PlanResponse toResponse(PlanStore.Stored saved) {
        AgentPlan plan = saved.plan();
        List<AgentActionResponse> actions = plan
            .actions()
            .stream()
            .map(action ->
                new AgentActionResponse(
                    action.id(),
                    action.tool().name(),
                    action.title(),
                    action.description(),
                    action.requiresConfirmation(),
                    action.parameters()
                )
            )
            .toList();
        boolean failed = PlanningFailure.fromNotes(plan.safetyNotes()).isPresent();
        PlanningStatus planning = plan.actions().isEmpty()
            ? PlanningStatus.NEEDS_INPUT
            : PlanningStatus.READY;
        if (failed) planning = PlanningStatus.FAILED;
        ExecutePlanResponse execution = saved.execution();
        if (
            execution == null &&
            List.of(ReviewedPlanStatus.RUNNING, ReviewedPlanStatus.UNKNOWN).contains(saved.status())
        ) execution = new ExecutePlanResponse(
            plan.id(),
            saved.status(),
            planStore.actionResults(plan)
        );
        return new PlanResponse(
            plan.id(),
            plan.summary(),
            plan.explanation(),
            actions.stream().anyMatch(AgentActionResponse::requiresConfirmation),
            plan.safetyNotes(),
            actions,
            plan.providerType(),
            plan.providerName(),
            plan.modelId(),
            plan.providerId(),
            plan.modelConfigId(),
            plan.fallbackUsed(),
            saved.version(),
            saved.digest(),
            saved.expiresAt(),
            planning,
            !failed && plan.actions().isEmpty() ? List.of(plan.explanation()) : List.of(),
            PlanResponseExecutionStatus.from(saved.status()),
            execution,
            !failed && plan.actions().isEmpty() ? plan.clarification() : null,
            reviews.previousIds(saved),
            null,
            restoredFrom(saved)
        );
    }

    private UUID restoredFrom(PlanStore.Stored saved) {
        Object id = planStore
            .context(
                saved.plan().id(),
                new AuthorizedPlanningContext.Scope(saved.plan().userId(), saved.accountId())
            )
            .get(DashboardReviewHistory.RESTORED_FROM);
        try {
            return id instanceof String value ? UUID.fromString(value) : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}

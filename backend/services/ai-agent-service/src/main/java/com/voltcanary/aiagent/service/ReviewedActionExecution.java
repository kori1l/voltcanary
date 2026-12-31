package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.audit.AuditLogger;
import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.dto.ActionExecutionResponse;
import com.voltcanary.aiagent.dto.ExecutePlanResponse;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.trace.AssistantTrace;
import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.common.web.UsageDenied;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Claims a reviewed plan, runs its actions at most once and records what became of each of them. */
@Component
@RequiredArgsConstructor
public class ReviewedActionExecution {

    private static final int RECONCILABLE_ACTION_COUNT = 1;
    private static final Set<AgentTool> INSPECTED_TOOLS = Set.of(
        AgentTool.CREATE_NATIVE_TABLE,
        AgentTool.UPDATE_VEHICLE_MONITORING
    );

    private final PlanStore planStore;
    private final ToolExecutor toolExecutor;
    private final AuditLogger auditLogger;
    private final AuthorizedPlanningContext contexts;
    private final CreationReconciliation reconciliation;
    private final CommercialClient commercial;
    private final Clock clock;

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
        requireConfirmation(user, plan, confirmed);
        UUID batch =
            saved.status() == ReviewedPlanStatus.READY &&
            confirmed &&
            (expectedVersion == null || expectedVersion == saved.version()) &&
            (digest == null || digest.equals(saved.digest()))
                ? ReviewedDeviceBatch.reserve(commercial, scope.accountId(), plan, saved.digest())
                : null;
        boolean claimed = planStore.claim(saved, scope, expectedVersion, digest);
        var mode = claimed ? Mode.FIRST_EXECUTION : recoveryMode(saved, confirmed);
        if (mode == Mode.NATIVE_INSPECTION) {
            claimed = planStore.claimNativeReceiptInspection(saved, scope);
        } else if (mode == Mode.RECONCILIATION || mode == Mode.GROUP_RESUMPTION) {
            claimed = planStore.claimReconciliation(saved, scope);
        }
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
            if (confirmed && mode != Mode.NATIVE_INSPECTION) {
                planStore.recordConfirmation(saved, scope);
            }

            auditLogger.record(
                user,
                "PLAN_EXECUTION_STARTED",
                plan.id(),
                null,
                Map.of("confirmed", confirmed)
            );
            var results = new Run(user, authorization, saved, scope, mode).actions();
            var status = status(results);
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
                settle(scope, batch);
            }
        }
    }

    private void requireConfirmation(AuthenticatedUser user, AgentPlan plan, boolean confirmed) {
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
    }

    /** Null when a plan that was already claimed can neither be reconciled nor resumed. */
    private Mode recoveryMode(PlanStore.Stored saved, boolean confirmed) {
        var plan = saved.plan();
        if (confirmed && DeviceGroup.resumable(plan, saved.status())) {
            return Mode.GROUP_RESUMPTION;
        }
        if (
            saved.status() != ReviewedPlanStatus.UNKNOWN ||
            plan.actions().size() != RECONCILABLE_ACTION_COUNT ||
            !reconciliation.supports(plan.actions().getFirst())
        ) {
            return null;
        }
        boolean expired = !saved.expiresAt().isAfter(clock.instant());
        return expired && INSPECTED_TOOLS.contains(plan.actions().getFirst().tool())
            ? Mode.NATIVE_INSPECTION
            : Mode.RECONCILIATION;
    }

    private static ReviewedPlanStatus status(List<ActionExecutionResponse> results) {
        boolean unknown = results
            .stream()
            .anyMatch(result -> result.status() == ActionExecutionStatus.UNKNOWN);
        boolean failed = results
            .stream()
            .anyMatch(result -> result.status() == ActionExecutionStatus.FAILED);
        boolean succeeded = results
            .stream()
            .anyMatch(result -> result.status() == ActionExecutionStatus.SUCCESS);
        if (unknown) {
            return ReviewedPlanStatus.UNKNOWN;
        }
        if (!failed) {
            return ReviewedPlanStatus.SUCCESS;
        }
        return succeeded ? ReviewedPlanStatus.PARTIAL_SUCCESS : ReviewedPlanStatus.FAILED;
    }

    private void settle(AuthorizedPlanningContext.Scope scope, UUID batch) {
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

    private static ActionExecutionResponse notDispatched(AgentAction action) {
        return new ActionExecutionResponse(
            action.id(),
            action.tool().name(),
            ActionExecutionStatus.READY,
            Map.of(),
            null
        );
    }

    private enum Mode {
        FIRST_EXECUTION,
        RECONCILIATION,
        /** The review expired, so only the receipt of the native owner may still be read. */
        NATIVE_INSPECTION,
        GROUP_RESUMPTION,
    }

    /** The actions of one claimed plan, in their reviewed order. */
    @RequiredArgsConstructor
    private final class Run {

        private final AuthenticatedUser user;
        private final String authorization;
        private final PlanStore.Stored saved;
        private final AuthorizedPlanningContext.Scope scope;
        private final Mode mode;
        private final Map<String, Object> outputs = new LinkedHashMap<>();

        private List<ActionExecutionResponse> actions() {
            var plan = saved.plan();
            boolean group = DeviceGroup.matches(plan);
            var results = new ArrayList<ActionExecutionResponse>();
            var recorded = new LinkedHashMap<UUID, ActionExecutionResponse>();
            if (mode == Mode.GROUP_RESUMPTION) {
                planStore.actionResults(plan).forEach(row -> recorded.put(row.actionId(), row));
            }
            boolean halted = false;
            for (AgentAction action : plan.actions()) {
                var previous = recorded.getOrDefault(action.id(), notDispatched(action));
                if (halted || previous.status() == ActionExecutionStatus.SUCCESS) {
                    results.add(previous);
                    continue;
                }
                var result = perform(action, previous);
                results.add(result);
                if (result.status() == ActionExecutionStatus.SUCCESS) {
                    continue;
                }
                if (!group) {
                    break;
                }
                // Later rows wait while the outcome of this owner write is uncertain.
                halted = result.status() == ActionExecutionStatus.UNKNOWN;
            }
            return results;
        }

        private ActionExecutionResponse perform(
            AgentAction action,
            ActionExecutionResponse previous
        ) {
            var planId = saved.plan().id();
            try (
                var trace = AssistantTrace.start(
                    mode == Mode.FIRST_EXECUTION ? "TOOL_EXECUTION" : "RECONCILIATION",
                    Map.of(
                        "reviewId",
                        planId,
                        "actionId",
                        action.id(),
                        "tool",
                        action.tool().name()
                    )
                )
            ) {
                if (mode == Mode.GROUP_RESUMPTION) {
                    planStore.actionRetried(saved, scope, action);
                } else {
                    planStore.actionStarted(saved, scope, action);
                }
                auditLogger.record(
                    user,
                    "ACTION_EXECUTION_STARTED",
                    planId,
                    action.id(),
                    Map.of("tool", action.tool().name())
                );
                var result = dispatch(action, previous);
                planStore.actionFinished(saved, scope, result);
                Map<String, Object> auditDetails = new LinkedHashMap<>();
                auditDetails.put("tool", action.tool().name());
                auditDetails.put("error", result.error());
                auditLogger.record(
                    user,
                    "ACTION_EXECUTION_" + result.status(),
                    planId,
                    action.id(),
                    auditDetails
                );
                var details = Map.<String, Object>of(
                    "result",
                    result.result() == null ? Map.of() : result.result()
                );
                if (result.status() == ActionExecutionStatus.SUCCESS) {
                    trace.success(details);
                } else {
                    trace.failure("ACTION_" + result.status(), details);
                }
                return result;
            }
        }

        private ActionExecutionResponse dispatch(
            AgentAction action,
            ActionExecutionResponse previous
        ) {
            String key = PlanStore.actionKey(
                scope,
                saved.plan().id(),
                saved.version(),
                action.id()
            );
            return switch (mode) {
                case FIRST_EXECUTION -> toolExecutor.execute(
                    action,
                    authorization,
                    user.userId(),
                    outputs,
                    key
                );
                case GROUP_RESUMPTION -> reconciliation.resumeRow(
                    action,
                    previous.status(),
                    authorization,
                    user.userId(),
                    key
                );
                case RECONCILIATION, NATIVE_INSPECTION -> reconciliation.reconcile(
                    action,
                    authorization,
                    user.userId(),
                    outputs,
                    key,
                    mode == Mode.NATIVE_INSPECTION
                );
            };
        }
    }
}

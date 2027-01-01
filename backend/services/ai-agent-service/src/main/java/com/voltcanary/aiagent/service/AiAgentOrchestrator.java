package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.audit.AuditLogger;
import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.dto.AgentActionResponse;
import com.voltcanary.aiagent.dto.ExecutePlanResponse;
import com.voltcanary.aiagent.dto.PlanResponse;
import com.voltcanary.aiagent.dto.PlanResponseExecutionStatus;
import com.voltcanary.aiagent.exception.ModelPlanningFailedException;
import com.voltcanary.aiagent.json.StableOrder;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.PlanningFailure;
import com.voltcanary.aiagent.model.PlanningStatus;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.trace.AssistantTrace;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import org.springframework.stereotype.Service;

@Service
public class AiAgentOrchestrator {

    private final CreationTaskPlanning planning;
    private final PlanStore planStore;
    private final AuditLogger auditLogger;
    private final AuthorizedPlanningContext contexts;
    private final PlanClarifications clarifications;
    private final ReviewedActionExecution execution;
    private final DashboardReviewHistory reviews;

    public AiAgentOrchestrator(
        CreationTaskPlanning planning,
        PlanStore planStore,
        AuditLogger auditLogger,
        AuthorizedPlanningContext contexts,
        PlanClarifications clarifications,
        ReviewedActionExecution execution
    ) {
        this.planning = planning;
        this.planStore = planStore;
        this.auditLogger = auditLogger;
        this.contexts = contexts;
        this.clarifications = clarifications;
        this.execution = execution;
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
        Consumer<String> confirmedName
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
        Consumer<String> confirmedName
    ) {
        var continuation = clarifications.prepare(user, parentId, answer, authorization);
        var parent = continuation.parent().plan();
        var input = StableOrder.copy(continuation.input());
        input.putAll(StableOrder.of(working));
        Function<AgentPlan, CreationTaskPlanning.PreparedTask> restore = draft ->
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
        return execution.execute(user, planId, confirmed, authorization, expectedVersion, digest);
    }

    private void recordReview(PlanStore.Stored saved) {
        AssistantTrace.event(
            "REVIEW",
            TraceStatus.SUCCEEDED,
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
        if (failed) {
            planning = PlanningStatus.FAILED;
        }
        ExecutePlanResponse execution = saved.execution();
        if (
            execution == null &&
            List.of(ReviewedPlanStatus.RUNNING, ReviewedPlanStatus.UNKNOWN).contains(saved.status())
        ) {
            execution = new ExecutePlanResponse(
                plan.id(),
                saved.status(),
                planStore.actionResults(plan)
            );
        }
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

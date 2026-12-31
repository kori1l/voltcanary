package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.domain.DashboardTaskLimits;
import com.voltcanary.aiagent.domain.DashboardTaskState;
import com.voltcanary.aiagent.domain.DashboardTurn;
import com.voltcanary.aiagent.dto.DashboardTaskRecovery;
import com.voltcanary.aiagent.dto.DashboardTaskSummary;
import com.voltcanary.aiagent.dto.DashboardTurnMetadata;
import com.voltcanary.aiagent.dto.PlanRequest;
import com.voltcanary.aiagent.dto.PlanResponse;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.port.DashboardTasks;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureKind;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Working-turn boundary. No remote work runs inside a task persistence transaction. */
@Service
public class DashboardTaskConversation {

    private final DashboardTasks tasks;
    private final AiAgentOrchestrator orchestrator;
    private final AuthorizedPlanningContext contexts;
    private final PlanClarifications clarifications;
    private final DashboardPlanningContext dashboards;
    private final PlanningInputGuard guard;
    private final DashboardTaskTurns turns;

    public DashboardTaskConversation(
        DashboardTasks tasks,
        AiAgentOrchestrator orchestrator,
        AuthorizedPlanningContext contexts,
        PlanClarifications clarifications,
        DashboardPlanningContext dashboards,
        PlanningInputGuard guard,
        DashboardTaskTurns turns
    ) {
        this.tasks = tasks;
        this.orchestrator = orchestrator;
        this.contexts = contexts;
        this.clarifications = clarifications;
        this.dashboards = dashboards;
        this.guard = guard;
        this.turns = turns;
    }

    public PlanResponse create(AuthenticatedUser user, PlanRequest request, String authorization) {
        guard.validate(request.message(), request.context());
        var metadata = request.metadata();
        validate(metadata);
        if (
            !dashboards.requested(request.message()) &&
            !(
                metadata.taskId() != null &&
                metadata.expectedTaskRevision() != null &&
                metadata.expectedTaskRevision() > DashboardTaskLimits.INITIAL_REVISION
            )
        ) {
            return orchestrator.createPlan(
                user,
                request.message(),
                request.context(),
                request.providerId(),
                request.modelConfigId(),
                authorization
            );
        }
        var scope = contexts.scope(user, authorization);
        var input = request.context() == null ? Map.<String, Object>of() : request.context();
        String fingerprint = turns.fingerprint(
            request.message(),
            input,
            null,
            metadata,
            request.providerId(),
            request.modelConfigId()
        );
        var stored = turns.replayed(user, scope, metadata, fingerprint, authorization);
        if (stored.isPresent()) {
            return stored.get();
        }
        DashboardTaskState state;
        boolean fresh =
            metadata.taskId() == null ||
            metadata.expectedTaskRevision() == null ||
            metadata.expectedTaskRevision() == DashboardTaskLimits.INITIAL_REVISION;
        if (fresh) {
            if (metadata.baseReviewId() != null) {
                throw conflict("An initial turn cannot select a review");
            }
            if (metadata.branchId() != null && !metadata.branchId().equals(metadata.taskId())) {
                throw conflict("Initial branch must match its task");
            }
            state = turns.initial(
                scope,
                metadata.taskId(),
                request.message(),
                input,
                request.providerId(),
                request.modelConfigId(),
                null,
                null
            );
        } else {
            state = tasks.find(
                scope.userId(),
                scope.accountId(),
                metadata.taskId(),
                metadata.branchId() == null ? metadata.taskId() : metadata.branchId()
            );
            if (state.lastAcceptedReviewId() != null) {
                throw conflict("Continue through the selected review");
            }
        }
        return turns.perform(
            new DashboardTaskTurns.Submission(
                user,
                state,
                request.message(),
                input,
                null,
                metadata,
                fresh,
                fingerprint,
                authorization
            )
        );
    }

    public PlanResponse clarify(
        AuthenticatedUser user,
        UUID parentId,
        String message,
        DashboardTurnMetadata metadata,
        String authorization
    ) {
        validate(metadata);
        guard.validate(message, Map.of());
        if (message.length() > DashboardTaskLimits.MAX_CLARIFICATION_CHARACTERS) {
            throw AiAgentFailure.CLARIFICATION_INVALID.because(
                "Clarification exceeds 2000 characters"
            );
        }
        var scope = contexts.scope(user, authorization);
        String fingerprint = turns.fingerprint(message, Map.of(), parentId, metadata, null, null);
        var stored = turns.replayed(user, scope, metadata, fingerprint, authorization);
        if (stored.isPresent()) {
            return stored.get();
        }
        var continuation = clarifications.prepare(user, parentId, message, authorization);
        var linked = tasks.review(scope.userId(), scope.accountId(), parentId);
        if (linked.isEmpty() && !dashboards.requested(continuation.message())) {
            return orchestrator.clarify(user, parentId, message, authorization);
        }
        if (metadata.baseReviewId() != null && !metadata.baseReviewId().equals(parentId)) {
            throw conflict("Selected review changed");
        }
        var selected = linked.isPresent()
            ? continued(scope, linked.get(), continuation, metadata)
            : new Selected(adopted(scope, continuation, metadata), true);
        return turns.perform(
            new DashboardTaskTurns.Submission(
                user,
                selected.state(),
                message,
                continuation.input(),
                parentId,
                metadata,
                selected.fresh(),
                fingerprint,
                authorization
            )
        );
    }

    /** The task a reply works on; a fresh one gets its own branch. */
    private record Selected(DashboardTaskState state, boolean fresh) {}

    private Selected continued(
        AuthorizedPlanningContext.Scope scope,
        DashboardTurn reviewed,
        PlanClarifications.Continuation continuation,
        DashboardTurnMetadata metadata
    ) {
        var snapshot = reviewed.outcome();
        if (
            (metadata.taskId() != null && !metadata.taskId().equals(snapshot.taskId())) ||
            (metadata.branchId() != null && !metadata.branchId().equals(snapshot.branchId()))
        ) {
            throw AiAgentFailure.DASHBOARD_TASK_NOT_FOUND.because("Dashboard task not found");
        }
        var current = tasks.find(
            scope.userId(),
            scope.accountId(),
            snapshot.taskId(),
            snapshot.branchId()
        );
        boolean fresh =
            metadata.requestId() == null ||
            (DashboardReviewHistory.reviewed(continuation.parent()) &&
                reviewed.revision() < current.revision() &&
                !continuation.parent().plan().id().equals(current.lastAcceptedReviewId()));
        return new Selected(fresh ? branch(snapshot) : current, fresh);
    }

    /** Starts a task from a review that was made before its conversation had one. */
    private DashboardTaskState adopted(
        AuthorizedPlanningContext.Scope scope,
        PlanClarifications.Continuation continuation,
        DashboardTurnMetadata metadata
    ) {
        if (
            (metadata.expectedTaskRevision() != null &&
                metadata.expectedTaskRevision() != DashboardTaskLimits.INITIAL_REVISION) ||
            (metadata.branchId() != null && !metadata.branchId().equals(metadata.taskId()))
        ) {
            throw conflict("Legacy review requires an initial working revision");
        }
        var input = continuation.input();
        String original =
            input.get("originalDashboardRequest") instanceof String text
                ? text
                : continuation.parent().plan().userMessage();
        UUID acceptedReview = continuation
            .parent()
            .plan()
            .actions()
            .stream()
            .anyMatch(
                action ->
                    action.tool() == AgentTool.CREATE_DASHBOARD &&
                    action.parameters().get("definition") instanceof Map<?, ?>
            )
            ? continuation.parent().plan().id()
            : null;
        return turns.initial(
            scope,
            metadata.taskId(),
            original,
            input,
            continuation.parent().plan().providerId(),
            continuation.parent().plan().modelConfigId(),
            acceptedReview,
            continuation.parent().expiresAt()
        );
    }

    public PlanResponse getPlan(AuthenticatedUser user, UUID planId, String authorization) {
        var response = orchestrator.getPlan(user, planId, authorization);
        var scope = contexts.scope(user, authorization);
        return tasks
            .review(scope.userId(), scope.accountId(), planId)
            .filter(turn -> turn.outcome() != null)
            .map(turn -> response.withTask(DashboardTaskSummary.of(turn.outcome())))
            .orElse(response);
    }

    public DashboardTaskRecovery recover(
        AuthenticatedUser user,
        UUID taskId,
        UUID branchId,
        String authorization
    ) {
        var scope = contexts.scope(user, authorization);
        var state = tasks.find(
            scope.userId(),
            scope.accountId(),
            taskId,
            branchId == null ? taskId : branchId
        );
        PlanResponse review = null;
        DashboardTaskSummary.SelectionStatus selectionStatus =
            DashboardTaskSummary.SelectionStatus.AVAILABLE;
        try {
            contexts.revalidate(
                state
                    .selection()
                    .deviceIds()
                    .stream()
                    .map(id ->
                        new AuthorizedPlanningContext.ResourceRef(
                            UUID.randomUUID().toString(),
                            PlanningResourceKind.DEVICE,
                            id.toString(),
                            Map.of()
                        )
                    )
                    .toList(),
                authorization
            );
            if (state.lastAcceptedReviewId() != null) {
                review = orchestrator.getPlan(user, state.lastAcceptedReviewId(), authorization);
            }
        } catch (ApplicationFailure unavailable) {
            if (
                unavailable.kind() != FailureKind.FORBIDDEN &&
                unavailable.kind() != FailureKind.NOT_FOUND
            ) {
                throw unavailable;
            }
            selectionStatus = DashboardTaskSummary.SelectionStatus.UNAVAILABLE;
        }
        var summary = DashboardTaskSummary.of(state).withSelectionStatus(selectionStatus);
        return new DashboardTaskRecovery(summary, review == null ? null : review.withTask(summary));
    }

    private static DashboardTaskState branch(DashboardTaskState snapshot) {
        return new DashboardTaskState(
            DashboardTaskLimits.SCHEMA_VERSION,
            snapshot.taskId(),
            UUID.randomUUID(),
            snapshot.userId(),
            snapshot.accountId(),
            snapshot.revision(),
            snapshot.originalRequest(),
            snapshot.name(),
            snapshot.selection(),
            snapshot.providerId(),
            snapshot.modelConfigId(),
            snapshot.lastAcceptedReviewId(),
            null,
            DashboardTaskState.Status.NEW,
            null,
            snapshot.expiresAt(),
            snapshot.pending()
        );
    }

    private static ApplicationFailure conflict(String message) {
        return AiAgentFailure.DASHBOARD_TASK_CONFLICT.because(message);
    }

    private static void validate(DashboardTurnMetadata metadata) {
        if (
            metadata.expectedTaskRevision() != null &&
            metadata.expectedTaskRevision() < DashboardTaskLimits.INITIAL_REVISION
        ) {
            throw AiAgentFailure.DASHBOARD_TASK_REVISION_INVALID.because(
                "Task revision must be nonnegative"
            );
        }
    }
}

package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.domain.DashboardTaskLimits;
import com.voltcanary.aiagent.domain.DashboardTaskState;
import com.voltcanary.aiagent.domain.DashboardTurn;
import com.voltcanary.aiagent.dto.DashboardTaskSummary;
import com.voltcanary.aiagent.dto.DashboardTurnMetadata;
import com.voltcanary.aiagent.dto.PlanResponse;
import com.voltcanary.aiagent.exception.FailureCategory;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.json.StableOrder;
import com.voltcanary.aiagent.model.PlanningFailure;
import com.voltcanary.aiagent.model.PlanningStatus;
import com.voltcanary.aiagent.port.DashboardTasks;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.settings.AiTaskProperties;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.stereotype.Component;

/** Accepts, plans and records one turn of a dashboard task; a repeated request gets the stored answer. */
@Component
public class DashboardTaskTurns {

    private static final Duration TURN_LEASE = Duration.ofMinutes(15);
    private static final String FINGERPRINT_ALGORITHM = "SHA-256";

    private final DashboardTasks tasks;
    private final AiAgentOrchestrator orchestrator;
    private final PlanningInputGuard guard;
    private final AiTaskProperties properties;
    private final ObjectMapper mapper;
    private final Clock clock;

    public DashboardTaskTurns(
        DashboardTasks tasks,
        AiAgentOrchestrator orchestrator,
        PlanningInputGuard guard,
        AiTaskProperties properties,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.tasks = tasks;
        this.orchestrator = orchestrator;
        this.guard = guard;
        this.properties = properties;
        this.mapper = mapper.copy().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
        this.clock = clock;
    }

    /** One user message for a task; the parent is the review it answers and is null for a new task. */
    record Submission(
        AuthenticatedUser user,
        DashboardTaskState state,
        String message,
        Map<String, Object> input,
        UUID parent,
        DashboardTurnMetadata metadata,
        boolean fresh,
        String hash,
        String authorization
    ) {}

    Optional<PlanResponse> replayed(
        AuthenticatedUser user,
        AuthorizedPlanningContext.Scope scope,
        DashboardTurnMetadata metadata,
        String fingerprint,
        String authorization
    ) {
        if (metadata.requestId() == null) {
            return Optional.empty();
        }
        return tasks
            .request(scope.userId(), scope.accountId(), metadata.requestId())
            .map(turn -> replay(user, turn, fingerprint, authorization));
    }

    PlanResponse perform(Submission submission) {
        guard.validate(submission.message(), submission.input());
        UUID requestId =
            submission.metadata().requestId() == null
                ? UUID.randomUUID()
                : submission.metadata().requestId();
        var existing = tasks.request(
            submission.state().userId(),
            submission.state().accountId(),
            requestId
        );
        if (existing.isPresent()) {
            return replay(
                submission.user(),
                existing.get(),
                submission.hash(),
                submission.authorization()
            );
        }
        var turn = new DashboardTurn(
            UUID.randomUUID(),
            requestId,
            submission.state().taskId(),
            submission.state().branchId(),
            submission.state().userId(),
            submission.state().accountId(),
            submission.hash(),
            submission.parent(),
            submission.state().revision() + 1,
            submission.message(),
            DashboardTurn.Status.PENDING,
            null,
            null,
            clock.instant().plus(TURN_LEASE),
            null
        );
        DashboardTaskState accepted;
        try {
            accepted = tasks.accept(
                submission.state(),
                turn,
                submission.metadata().expectedTaskRevision(),
                submission.fresh()
            );
        } catch (ApplicationFailure conflict) {
            var duplicate = tasks.request(
                submission.state().userId(),
                submission.state().accountId(),
                requestId
            );
            if (duplicate.isPresent()) {
                return replay(
                    submission.user(),
                    duplicate.get(),
                    submission.hash(),
                    submission.authorization()
                );
            }
            throw conflict;
        }
        var working = new DashboardWorkingTask(tasks, accepted);
        try {
            var result = plan(submission, working, turn);
            String failure = failure(result);
            var outcome = working
                .state()
                .finish(result.planId(), result.planningStatus() == PlanningStatus.READY, failure);
            tasks.finish(outcome, finished(turn, outcome, result.planId(), failure));
            return result.withTask(DashboardTaskSummary.of(outcome));
        } catch (RuntimeException failure) {
            String category = FailureCategory.of(failure);
            var outcome = working.state().finish(null, false, category);
            tasks.finish(outcome, finished(turn, outcome, null, category));
            throw failure;
        }
    }

    private PlanResponse plan(
        Submission submission,
        DashboardWorkingTask working,
        DashboardTurn turn
    ) {
        var state = submission.state();
        String message = submission.message();
        boolean reply = submission.parent() != null;
        if (reply) {
            working.confirmSelectedSource(submission.input());
        }
        if (submission.fresh() && reply && state.name() == null) {
            String legacyName = DashboardTaskContext.confirmedLegacyName(
                submission.input(),
                state.originalRequest()
            );
            if (legacyName != null) {
                working.confirmName(legacyName, DashboardTaskState.Provenance.USER_EXPLICIT);
            }
        }
        String acceptedDefault = acceptedDefault(submission);
        if (acceptedDefault != null) {
            working.confirmName(
                acceptedDefault,
                DashboardTaskState.Provenance.USER_ACCEPTED_DEFAULT
            );
        }
        String explicit = DashboardTaskContext.explicitName(
            message,
            !reply && submission.fresh() ? submission.input() : Map.of()
        );
        if (explicit != null) {
            working.confirmName(
                explicit,
                explicit.equals(acceptedDefault)
                    ? DashboardTaskState.Provenance.USER_ACCEPTED_DEFAULT
                    : DashboardTaskState.Provenance.USER_EXPLICIT
            );
        }
        var values = StableOrder.copy(submission.input());
        values.putAll(StableOrder.of(DashboardTaskContext.input(working.state())));
        values.put("dashboardTurnId", turn.turnId().toString());
        Consumer<String> name = candidate ->
            confirmProposedName(submission, working, candidate, acceptedDefault, explicit);
        String combined =
            state.originalRequest() + AssistantMessages.USER_CLARIFICATION.text() + message;
        var result = reply
            ? orchestrator.clarify(
                  submission.user(),
                  submission.parent(),
                  message,
                  submission.authorization(),
                  values,
                  name
              )
            : orchestrator.createPlan(
                  submission.user(),
                  submission.fresh() ? message : combined,
                  values,
                  state.providerId(),
                  state.modelConfigId(),
                  submission.authorization(),
                  name
              );
        working.restore(result, explicit);
        return result;
    }

    private static String acceptedDefault(Submission submission) {
        return submission.metadata().acceptedSuggestion() &&
            submission.input().get("priorSuggestedValues") instanceof Map<?, ?> suggestions &&
            suggestions.get("name") instanceof String name &&
            !name.isBlank() &&
            name.length() <= DashboardTaskLimits.MAX_NAME_CHARACTERS
            ? name
            : null;
    }

    /** A name proposed by the model is kept only when the user accepted it or wrote it in this message. */
    private static void confirmProposedName(
        Submission submission,
        DashboardWorkingTask working,
        String candidate,
        String acceptedDefault,
        String explicit
    ) {
        if (explicit != null && !explicit.equals(candidate)) {
            return;
        }
        if (
            working.state().name() != null &&
            !working.state().name().value().equals(candidate) &&
            explicit == null &&
            !submission.metadata().acceptedSuggestion() &&
            !DashboardTaskContext.grounded(candidate, submission.message())
        ) {
            return;
        }
        if (candidate.equals(acceptedDefault)) {
            working.confirmName(candidate, DashboardTaskState.Provenance.USER_ACCEPTED_DEFAULT);
        } else if (DashboardTaskContext.grounded(candidate, submission.message())) {
            working.confirmName(candidate, DashboardTaskState.Provenance.USER_EXPLICIT);
        }
    }

    private static String failure(PlanResponse result) {
        return PlanningFailure.fromNotes(result.safetyNotes())
            .map(value ->
                value == PlanningFailure.PREPARATION_FAILED
                    ? "PREPARATION_FAILED"
                    : "PROVIDER_FAILURE"
            )
            .orElse(result.planningStatus() == PlanningStatus.FAILED ? "PREPARATION_FAILED" : null);
    }

    private PlanResponse replay(
        AuthenticatedUser user,
        DashboardTurn turn,
        String hash,
        String authorization
    ) {
        if (!turn.payloadHash().equals(hash)) {
            throw conflict("Request identity already has a different payload");
        }
        tasks.find(turn.userId(), turn.accountId(), turn.taskId(), turn.branchId());
        if (turn.reviewId() != null) {
            return orchestrator
                .getPlan(user, turn.reviewId(), authorization)
                .withTask(DashboardTaskSummary.of(turn.outcome()));
        }
        if (turn.status() == DashboardTurn.Status.PENDING) {
            throw conflict("Dashboard turn in progress; recover its task");
        }
        throw FailureCategory.recorded(
            turn.failureCategory(),
            "Recorded planning failure; send a new request to retry"
        );
    }

    DashboardTaskState initial(
        AuthorizedPlanningContext.Scope scope,
        UUID requestedId,
        String original,
        Map<String, Object> input,
        UUID provider,
        UUID model,
        UUID review,
        Instant reviewExpiry
    ) {
        UUID id = requestedId == null ? UUID.randomUUID() : requestedId;
        Instant expires = clock.instant().plus(properties.getExpiry());
        if (reviewExpiry != null && reviewExpiry.isBefore(expires)) {
            expires = reviewExpiry;
        }
        return new DashboardTaskState(
            DashboardTaskLimits.SCHEMA_VERSION,
            id,
            id,
            scope.userId(),
            scope.accountId(),
            DashboardTaskLimits.INITIAL_REVISION,
            original,
            null,
            DashboardTaskContext.selection(input),
            provider,
            model,
            review,
            null,
            DashboardTaskState.Status.NEW,
            null,
            expires,
            List.of()
        );
    }

    private static DashboardTurn finished(
        DashboardTurn turn,
        DashboardTaskState state,
        UUID review,
        String failure
    ) {
        return new DashboardTurn(
            turn.turnId(),
            turn.requestId(),
            turn.taskId(),
            turn.branchId(),
            turn.userId(),
            turn.accountId(),
            turn.payloadHash(),
            turn.baseReviewId(),
            turn.revision(),
            turn.message(),
            failure == null ? DashboardTurn.Status.COMPLETED : DashboardTurn.Status.FAILED,
            failure,
            review,
            turn.leaseUntil(),
            state
        );
    }

    String fingerprint(
        String message,
        Map<String, Object> input,
        UUID parent,
        DashboardTurnMetadata metadata,
        UUID provider,
        UUID model
    ) {
        try {
            var payload = new LinkedHashMap<String, Object>();
            payload.put("message", message);
            payload.put("input", input);
            payload.put("parent", parent);
            payload.put("metadata", metadata);
            payload.put("provider", provider);
            payload.put("model", model);
            return HexFormat.of().formatHex(
                MessageDigest.getInstance(FINGERPRINT_ALGORITHM).digest(
                    mapper.writeValueAsBytes(payload)
                )
            );
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot fingerprint dashboard turn", failure);
        }
    }

    private static ApplicationFailure conflict(String message) {
        return AiAgentFailure.DASHBOARD_TASK_CONFLICT.because(message);
    }
}

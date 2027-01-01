package com.voltcanary.aiagent.orchestration.plan;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.conflict;
import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.reject;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.ConfirmationRequest;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.ControlRequest;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Diagnostic;
import com.voltcanary.aiagent.orchestration.contract.ControlAction;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import com.voltcanary.aiagent.orchestration.routing.ModelRouting;
import com.voltcanary.aiagent.port.AssistantTraceRecorder;
import com.voltcanary.aiagent.trace.AssistantTrace;
import com.voltcanary.common.web.UsageDenied;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import lombok.RequiredArgsConstructor;

/** Typed user controls use no language routing, model call or independent retry budget. */
public final class IntentPlanActions {

    /** Every parallel confirmation commits a few times, so a short bounded race is expected. */
    private static final int MAX_COMMIT_ATTEMPTS = 20;

    private final IntentPlanStore store;
    private final OrchestrationPorts.Receipts receipts;
    private final IntentReviewLifecycle lifecycle;
    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final AssistantTraceRecorder traces;
    private final AttemptLedger ledger;
    private final AgentGraphRunner runner;

    public IntentPlanActions(
        IntentPlanStore store,
        OrchestrationPorts.Receipts receipts,
        ObjectMapper mapper,
        ProtocolValidator validator,
        AssistantTraceRecorder traces,
        AttemptLedger ledger,
        AgentGraphRunner runner
    ) {
        this.store = store;
        this.receipts = receipts;
        this.lifecycle = new IntentReviewLifecycle(receipts);
        this.mapper = mapper;
        this.validator = validator;
        this.traces = traces;
        this.ledger = ledger;
        this.runner = runner;
    }

    public IntentPlans.State confirm(
        OrchestrationPorts.Session session,
        UUID planId,
        ConfirmationRequest request
    ) {
        return execute(
            session,
            planId,
            request,
            AssistantMessages.CONFIRMED_REVIEW.text() + request.reviewId()
        );
    }

    /** The same fences and receipt as a confirmation, without a claim that the user confirmed. */
    public IntentPlans.State read(
        OrchestrationPorts.Session session,
        UUID planId,
        ConfirmationRequest request
    ) {
        return execute(session, planId, request, AssistantMessages.AUTOMATIC_READ.text());
    }

    private IntentPlans.State execute(
        OrchestrationPorts.Session session,
        UUID planId,
        ConfirmationRequest request,
        String message
    ) {
        validator.validate("confirmationRequest", mapper.valueToTree(request));
        var state = store.read(session.owner(), planId);
        var claim = store.begin(
            session.owner(),
            state,
            UUID.fromString(request.requestId()),
            request.expectedRevision(),
            OrchestrationRequestKind.CONFIRMATION,
            json(request),
            message,
            false
        );
        if (!claim.claimed()) {
            return claim.state();
        }
        var work = new ConfirmationWork(claim.token(), claim.state());
        try (
            var trace = AssistantTrace.open(traces, correlation(work.token));
            var span = AssistantTrace.start(
                "EXECUTION",
                Map.of("reviewId", request.reviewId(), "stepId", request.stepId())
            )
        ) {
            requireEngine(work.state);
            confirmationGraph(work, session, request);
            span.success(Map.of("status", work.state.status()));
            return work.state;
        } catch (RuntimeException failure) {
            if (work.dispatched) {
                return commit(
                    work,
                    session,
                    current -> uncertain(current, request.stepId()),
                    ignored -> AssistantMessages.OUTCOME_UNKNOWN_EXECUTION_WAS_NOT_RETRIED.text(),
                    true
                );
            }
            commit(
                work,
                session,
                current -> current,
                ignored -> AssistantMessages.CONFIRMATION_REJECTED_REVIEW_OR_ACCESS_CHANGED.text(),
                true
            );
            throw failure;
        }
    }

    private static IntentPlans.State uncertain(IntentPlans.State state, String stepId) {
        var step = state.step(stepId);
        return IntentPlans.replace(
            state,
            IntentPlans.step(
                step,
                StepStatus.UNKNOWN,
                step.reviewId(),
                step.receiptId(),
                new Diagnostic(
                    "EXECUTION",
                    "RECEIPT_RECONCILIATION_REQUIRED",
                    AssistantMessages.CHECK_THE_SAVED_RECEIPT.text(),
                    List.of(),
                    false
                )
            ),
            PlanStatus.FAILED,
            null
        );
    }

    /**
     * Applies this step's change to the latest plan. Only another confirmation may have moved the
     * revision; the store still rejects a request that was cancelled, expired or replaced.
     */
    private IntentPlans.State commit(
        ConfirmationWork work,
        OrchestrationPorts.Session session,
        UnaryOperator<IntentPlans.State> change,
        Function<IntentPlans.State, String> reply,
        boolean terminal
    ) {
        for (int attempt = 1; ; attempt++) {
            var current = store.read(session.owner(), work.state.planId());
            if (current.status() == PlanStatus.CANCELLED) {
                throw conflict("LATE_EXECUTION_RESULT_REQUIRES_RECONCILIATION");
            }
            var token = token(work.token, current.revision());
            var next = change.apply(current);
            try {
                work.state = store.commit(token, next, reply.apply(next), terminal);
                work.token = token(token, work.state.revision());
                return work.state;
            } catch (IntentPlans.Rejected changed) {
                if (
                    !IntentPlanStore.STALE_REVISION.equals(changed.getMessage()) ||
                    attempt == MAX_COMMIT_ATTEMPTS
                ) {
                    throw changed;
                }
            }
        }
    }

    private void requireEngine(IntentPlans.State state) {
        // Saved pre-graph reviews remain executable under their original explicit confirmation.
        if (
            state.execution() != null &&
            (!runner.engine().equals(state.execution().engine()) ||
                !runner.version().equals(state.execution().definition()))
        ) {
            throw conflict("GRAPH_ENGINE_VERSION_CHANGED");
        }
    }

    private void confirmationGraph(
        ConfirmationWork work,
        OrchestrationPorts.Session session,
        ConfirmationRequest request
    ) {
        var nodes = List.of(
            new AgentGraphRunner.Node(
                "validate_confirmation",
                () -> {
                    var step = work.state.step(request.stepId());
                    work.review = work.state.reviews().get(step.stepId());
                    if (
                        !(step.status() == StepStatus.WAITING_CONFIRMATION) ||
                        work.review == null ||
                        !work.review.reviewId().toString().equals(request.reviewId()) ||
                        work.review.version() != request.expectedVersion() ||
                        !work.review.digest().equals(request.payloadDigest())
                    ) {
                        throw conflict("REVIEW_CONFIRMATION_CHANGED");
                    }
                    new ConfirmedInputs(receipts).resolve(work.state, step.stepId(), session);
                    if (
                        receipts.inspect(work.review, session).status() != ReviewedPlanStatus.READY
                    ) {
                        throw conflict("REVIEW_NOT_READY");
                    }
                    return "dispatch";
                },
                Set.of("dispatch")
            ),
            new AgentGraphRunner.Node(
                "dispatch",
                () -> {
                    var step = work.state.step(request.stepId());
                    work.change = current -> dispatch(current, step.stepId(), work.review);
                    return "execute";
                },
                Set.of("execute")
            ),
            new AgentGraphRunner.Node(
                "execute",
                () -> {
                    work.dispatched = true;
                    try {
                        work.executed = receipts.execute(work.review, session);
                    } catch (UsageDenied denial) {
                        // Batch admission happens before the owner claims or executes the review.
                        work.dispatched = false;
                        throw denial;
                    }
                    return "readback";
                },
                Set.of("readback")
            ),
            new AgentGraphRunner.Node(
                "readback",
                () -> {
                    work.change = current -> lifecycle.collect(current, request.stepId(), session);
                    return "confirmed";
                },
                Set.of("confirmed")
            ),
            new AgentGraphRunner.Node(
                "confirmed",
                () -> AgentGraphRunner.END,
                Set.of(AgentGraphRunner.END)
            )
        );
        runner.run(
            "validate_confirmation",
            nodes,
            work.state.planId() + ":" + work.token.requestId(),
            new ConfirmationJournal(work, session, request.stepId())
        );
    }

    private static IntentPlans.State dispatch(
        IntentPlans.State state,
        String stepId,
        IntentPlans.Review review
    ) {
        var step = state.step(stepId);
        if (
            step.status() != StepStatus.WAITING_CONFIRMATION ||
            !review.equals(state.reviews().get(stepId))
        ) {
            throw conflict("REVIEW_CONFIRMATION_CHANGED");
        }
        return IntentPlans.replace(
            state,
            IntentPlans.step(step, StepStatus.EXECUTING, step.reviewId(), null, null),
            PlanStatus.ACTIVE,
            null
        );
    }

    private IntentPlans.State checkpoint(
        IntentPlans.State state,
        IntentPlans.Token token,
        AgentGraphRunner.Checkpoint position
    ) {
        if (state.execution() == null) {
            return state;
        }
        return state.execution(
            new IntentPlans.GraphExecution(
                runner.engine(),
                runner.version(),
                token.requestId().toString(),
                position.id(),
                position.node(),
                position.next(),
                position.values()
            )
        );
    }

    /** Stores every position of the confirmation; the receipt itself stays with its owner. */
    @RequiredArgsConstructor
    private final class ConfirmationJournal implements AgentGraphRunner.Persistence {

        private final ConfirmationWork work;
        private final OrchestrationPorts.Session session;
        private final String stepId;

        @Override
        public Optional<AgentGraphRunner.Checkpoint> load() {
            return Optional.empty();
        }

        @Override
        public void save(AgentGraphRunner.Checkpoint position) {
            boolean terminal = position.next().equals(AgentGraphRunner.END);
            var change = work.change;
            work.change = UnaryOperator.identity();
            commit(
                work,
                session,
                current -> checkpoint(change.apply(current), work.token, position),
                next ->
                    terminal
                        ? ExecutionReply.render(next.step(stepId).status(), work.executed)
                        : null,
                terminal
            );
        }
    }

    private static final class ConfirmationWork {

        private UnaryOperator<IntentPlans.State> change = UnaryOperator.identity();
        private IntentPlans.Token token;
        private IntentPlans.State state;
        private IntentPlans.Review review;
        private IntentPlans.Receipt executed;
        private boolean dispatched;

        private ConfirmationWork(IntentPlans.Token token, IntentPlans.State state) {
            this.token = token;
            this.state = state;
        }
    }

    public IntentPlans.State control(
        OrchestrationPorts.Session session,
        UUID planId,
        ControlRequest request
    ) {
        validator.validate("controlRequest", mapper.valueToTree(request));
        var current = store.read(session.owner(), planId);
        var claim = store.begin(
            session.owner(),
            current,
            UUID.fromString(request.requestId()),
            request.expectedRevision(),
            OrchestrationRequestKind.CONTROL,
            json(request),
            AssistantMessages.PLAN_CONTROL.text() + request.action(),
            request.action() == ControlAction.CANCEL
        );
        if (!claim.claimed()) {
            return claim.state();
        }
        var state = claim.state();
        try (
            var trace = AssistantTrace.open(traces, correlation(claim.token()));
            var span = AssistantTrace.start("CONTROL", Map.of("action", request.action()))
        ) {
            state = switch (request.action()) {
                case CANCEL -> cancel(state, session);
                case RETRY -> retry(state, request.stepId(), session);
                case RESUME -> resume(state);
            };
            state = store.commit(
                claim.token(),
                state,
                AssistantMessages.PLAN_STATUS.text() + state.status(),
                true
            );
            if (request.action() == ControlAction.CANCEL) {
                cancelAttempts(claim.token(), state, session);
            }
            span.success(Map.of("status", state.status()));
            return state;
        } catch (RuntimeException failure) {
            if (store.read(session.owner(), planId).revision() == claim.token().revision()) {
                store.commit(
                    claim.token(),
                    claim.state(),
                    AssistantMessages.CONTROL_REJECTED_SAVED_RESULTS_REMAIN_AVAILABLE.text(),
                    true
                );
            }
            throw failure;
        }
    }

    private static IntentPlans.State resume(IntentPlans.State state) {
        if (
            !Set.of(PlanStatus.PAUSED, PlanStatus.ACTIVE, PlanStatus.WAITING_DATA).contains(
                state.status()
            )
        ) {
            throw conflict("PLAN_NOT_RESUMABLE");
        }
        return state.revise(
            state.revision(),
            PlanStatus.ACTIVE,
            IntentPlanGraph.refresh(state.steps()),
            state.goals(),
            state.facts(),
            state.pendingQuestion(),
            state.focus(),
            state.skills(),
            state.reviews(),
            state.outputs()
        );
    }

    private void cancelAttempts(
        IntentPlans.Token token,
        IntentPlans.State state,
        OrchestrationPorts.Session session
    ) {
        try {
            ledger.cancel(
                new AttemptLedger.Turn(
                    session.owner(),
                    state.conversationId(),
                    state.planId(),
                    token.requestId()
                )
            );
        } catch (ModelRouting.Stop unavailable) {
            if (!unavailable.getMessage().equals("BUDGET_UNAVAILABLE")) {
                throw unavailable;
            } // No provider attempt exists yet.
        }
    }

    private IntentPlans.State cancel(IntentPlans.State state, OrchestrationPorts.Session session) {
        var reviews = new HashMap<>(state.reviews());
        var steps = state
            .steps()
            .stream()
            .map(step -> {
                if (
                    Set.of(
                        StepStatus.SUCCEEDED,
                        StepStatus.SUPERSEDED,
                        StepStatus.UNKNOWN,
                        StepStatus.CANCELLED
                    ).contains(step.status())
                ) {
                    return step;
                }
                if (step.status() == StepStatus.EXECUTING) {
                    return IntentPlans.step(
                        step,
                        StepStatus.UNKNOWN,
                        step.reviewId(),
                        step.receiptId(),
                        new Diagnostic(
                            "EXECUTION",
                            "CANCELLED_IN_FLIGHT",
                            AssistantMessages.CHECK_THE_SAVED_RECEIPT.text(),
                            List.of(),
                            false
                        )
                    );
                }
                var review = reviews.remove(step.stepId());
                if (review != null) {
                    receipts.invalidate(review, session);
                }
                return IntentPlans.step(step, StepStatus.CANCELLED, null, step.receiptId(), null);
            })
            .toList();
        return state.revise(
            state.revision(),
            PlanStatus.CANCELLED,
            steps,
            state.goals(),
            state.facts(),
            null,
            state.focus(),
            state.skills(),
            reviews,
            state.outputs()
        );
    }

    private IntentPlans.State retry(
        IntentPlans.State state,
        String stepId,
        OrchestrationPorts.Session session
    ) {
        if (stepId == null) {
            throw reject("RETRY_STEP_REQUIRED");
        }
        var step = state.step(stepId);
        if (Set.of(StepStatus.UNKNOWN, StepStatus.EXECUTING).contains(step.status())) {
            return lifecycle.reconcile(state, stepId, session);
        }
        if (
            state.status() == PlanStatus.CANCELLED ||
            !Set.of(StepStatus.FAILED, StepStatus.PREPARING).contains(step.status())
        ) {
            throw conflict("STEP_NOT_RETRYABLE");
        }
        var review = state.reviews().get(stepId);
        if (review != null && receipts.resumesRows(review, session)) {
            return lifecycle.resumeRows(state, stepId, session);
        }
        if (
            review != null &&
            receipts
                .inspect(review, session)
                .actions()
                .values()
                .stream()
                .anyMatch(action -> action.status() == ActionExecutionStatus.SUCCESS)
        ) {
            throw conflict("PARTIAL_REVIEW_REQUIRES_AMEND");
        }
        var reviews = new HashMap<>(state.reviews());
        if (review != null) {
            receipts.invalidate(review, session);
        }
        reviews.remove(stepId);
        var next = IntentPlans.replace(
            state,
            IntentPlans.step(step, StepStatus.BLOCKED, null, step.receiptId(), null),
            PlanStatus.ACTIVE,
            null
        );
        return next.revise(
            next.revision(),
            next.status(),
            IntentPlanGraph.refresh(next.steps()),
            next.goals(),
            next.facts(),
            null,
            next.focus(),
            next.skills(),
            reviews,
            next.outputs()
        );
    }

    private AssistantTraceRecorder.Correlation correlation(IntentPlans.Token token) {
        return new AssistantTraceRecorder.Correlation(
            token.owner(),
            token.conversationId(),
            token.messageId(),
            token.requestId(),
            token.requestId()
        );
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException failure) {
            throw reject("REQUEST_ENCODING");
        }
    }

    private static IntentPlans.Token token(IntentPlans.Token old, long revision) {
        return new IntentPlans.Token(
            old.owner(),
            old.conversationId(),
            old.planId(),
            old.requestId(),
            old.messageId(),
            revision,
            old.primaryCallId(),
            old.replanCallId(),
            old.message(),
            old.answeredQuestion()
        );
    }
}

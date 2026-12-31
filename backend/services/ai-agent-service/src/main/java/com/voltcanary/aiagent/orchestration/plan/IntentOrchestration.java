package com.voltcanary.aiagent.orchestration.plan;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.conflict;
import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.reject;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Focus;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.TurnSubmit;
import com.voltcanary.aiagent.orchestration.contract.FocusOrigin;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import com.voltcanary.aiagent.port.AssistantTraceRecorder;
import com.voltcanary.aiagent.service.PlanningInputGuard;
import com.voltcanary.aiagent.trace.AssistantTrace;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.web.UsageDenied;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** Domain node handlers. The injected library runner owns traversal; generation stays opt-in. */
public final class IntentOrchestration {

    private static final long INITIAL_RESOURCE_CURSOR = 0L;
    private static final int RESOURCE_CONTEXT_PAGE_SIZE = 100;
    private static final int RESOURCE_OVERFLOW_PROBE_SIZE = 1;

    public record Runtime(
        ObjectMapper mapper,
        ProtocolValidator validator,
        Clock clock,
        Duration expiry,
        AssistantTraceRecorder traces,
        AgentGraphRunner runner,
        OrchestrationPorts.Consultation consultation,
        OrchestrationPorts.Admissions admissions
    ) {
        public Runtime(
            ObjectMapper mapper,
            ProtocolValidator validator,
            Clock clock,
            Duration expiry,
            AssistantTraceRecorder traces,
            AgentGraphRunner runner
        ) {
            this(
                mapper,
                validator,
                clock,
                expiry,
                traces,
                runner,
                (input, step, session, nameRequested) -> false,
                (turn, requestDigest) -> {}
            );
        }
    }

    public record Skills(Set<String> authorized, Set<String> capabilities) {
        public Skills {
            authorized = Set.copyOf(authorized);
            capabilities = Set.copyOf(capabilities);
        }
    }

    private final IntentPlanStore store;
    private final IntentPlanGraph graph;
    private final OrchestrationPorts.Models models;
    private final OrchestrationPorts.Receipts receipts;
    private final ConfirmedInputs inputs;
    private final Runtime runtime;
    private final IntentTurnJournal journal;
    private final IntentPlannerDecisions decisions;
    private final IntentStepPreparation preparation;

    public IntentOrchestration(
        IntentPlanStore store,
        IntentPlanGraph graph,
        OrchestrationPorts.Models models,
        OrchestrationPorts.CommandReviews compiler,
        OrchestrationPorts.Receipts receipts,
        Runtime runtime
    ) {
        this.store = store;
        this.graph = graph;
        this.models = models;
        this.receipts = receipts;
        this.inputs = new ConfirmedInputs(receipts);
        this.runtime = runtime;
        journal = new IntentTurnJournal(store, runtime);
        decisions = new IntentPlannerDecisions(store, graph, receipts, runtime, journal);
        preparation = new IntentStepPreparation(
            store,
            graph,
            models,
            compiler,
            receipts,
            inputs,
            runtime,
            journal
        );
    }

    public IntentPlans.State submit(
        OrchestrationPorts.Session session,
        UUID conversation,
        UUID planId,
        TurnSubmit request,
        String policyId,
        String policyVersion,
        Skills skills
    ) {
        return submit(
            session,
            conversation,
            planId,
            request,
            policyId,
            policyVersion,
            skills,
            null
        );
    }

    public IntentPlans.State submit(
        OrchestrationPorts.Session session,
        UUID conversation,
        UUID planId,
        TurnSubmit request,
        String policyId,
        String policyVersion,
        Skills skills,
        Long conversationRevision
    ) {
        runtime.validator().validate("turnSubmit", runtime.mapper().valueToTree(request));
        new PlanningInputGuard().validate(request.message(), Map.of());
        if (!request.routing().policyId().equals(policyId)) throw conflict(
            "ROUTING_POLICY_CHANGED"
        );
        var seed =
            planId == null
                ? seed(
                      conversation,
                      UUID.nameUUIDFromBytes(
                          (conversation + ":" + request.requestId()).getBytes(
                              StandardCharsets.UTF_8
                          )
                      ),
                      policyId,
                      policyVersion
                  )
                : store.read(session.owner(), planId);
        if (
            !seed.conversationId().equals(conversation) ||
            !seed.policyId().equals(policyId) ||
            !seed.policyVersion().equals(policyVersion)
        ) throw conflict("PLAN_POLICY_OR_CONVERSATION_CHANGED");
        requireEngineOrStoredReplay(seed, session, UUID.fromString(request.requestId()));
        var claim = store.begin(
            session.owner(),
            seed,
            UUID.fromString(request.requestId()),
            request.expectedRevision(),
            OrchestrationRequestKind.TURN,
            json(request),
            request.message(),
            false,
            conversationRevision
        );
        if (!claim.claimed()) return claim.state();
        var turn = new IntentTurn(claim.token(), claim.state(), session, skills);
        try (
            var trace = AssistantTrace.open(runtime.traces(), turn.correlation());
            var span = AssistantTrace.start("TURN", Map.of("planId", seed.planId()))
        ) {
            if (
                request.replyToQuestionId() != null &&
                (turn.token.answeredQuestion() == null ||
                    !turn.token.answeredQuestion().questionId().equals(request.replyToQuestionId()))
            ) throw conflict("QUESTION_CHANGED");
            if (
                Set.of(PlanStatus.CANCELLED, PlanStatus.EXPIRED, PlanStatus.SUCCEEDED).contains(
                    turn.state.status()
                ) &&
                !turn.state.steps().isEmpty()
            ) throw conflict("TERMINAL_PLAN_REQUIRES_NEW_PLAN");
            runtime
                .admissions()
                .accepted(
                    new AttemptLedger.Turn(
                        session.owner(),
                        conversation,
                        seed.planId(),
                        UUID.fromString(request.requestId())
                    ),
                    SkillRegistry.digest(json(request))
                );
            run(turn, request);
            span.success(Map.of("status", turn.state.status()));
        } catch (RuntimeException failure) {
            journal.fail(turn, failure);
            if (failure instanceof UsageDenied denied) throw denied;
        }
        return turn.state;
    }

    private void run(IntentTurn turn, TurnSubmit request) {
        var nodes = List.of(
            node(
                turn,
                IntentTurnNode.AUTHORIZE,
                () -> authorize(turn, request),
                IntentTurnNode.PREPARE,
                IntentTurnNode.PLAN
            ),
            node(
                turn,
                IntentTurnNode.PLAN,
                () -> plan(turn),
                IntentTurnNode.PREPARE,
                IntentTurnNode.FINISH
            ),
            node(
                turn,
                IntentTurnNode.PREPARE,
                () -> preparation.prepare(turn, request),
                IntentTurnNode.STEP
            ),
            node(
                turn,
                IntentTurnNode.STEP,
                () -> step(turn),
                IntentTurnNode.ACCEPT,
                IntentTurnNode.FINISH
            ),
            node(
                turn,
                IntentTurnNode.ACCEPT,
                () -> acceptStep(turn),
                IntentTurnNode.PLAN,
                IntentTurnNode.COMPILE,
                IntentTurnNode.FINISH
            ),
            node(
                turn,
                IntentTurnNode.COMPILE,
                () -> preparation.compile(turn),
                IntentTurnNode.REPAIR,
                IntentTurnNode.FINISH
            ),
            node(turn, IntentTurnNode.REPAIR, () -> repair(turn), IntentTurnNode.ACCEPT),
            new AgentGraphRunner.Node(
                IntentTurnNode.FINISH.id(),
                () -> {
                    journal.ensureCurrent(turn);
                    return AgentGraphRunner.END;
                },
                Set.of(AgentGraphRunner.END)
            )
        );
        runtime
            .runner()
            .run(
                IntentTurnNode.AUTHORIZE.id(),
                nodes,
                turn.state.planId() + ":" + turn.token.requestId(),
                journal.checkpoints(turn)
            );
        if (!turn.finished) throw reject("GRAPH_TURN_NOT_COMMITTED");
    }

    private AgentGraphRunner.Node node(
        IntentTurn turn,
        IntentTurnNode node,
        Supplier<IntentTurnNode> action,
        IntentTurnNode... targets
    ) {
        return new AgentGraphRunner.Node(
            node.id(),
            () -> {
                journal.ensureCurrent(turn);
                return action.get().id();
            },
            Arrays.stream(targets).map(IntentTurnNode::id).collect(Collectors.toUnmodifiableSet())
        );
    }

    private IntentTurnNode authorize(IntentTurn turn, TurnSubmit request) {
        importResources(turn);
        for (var fact : turn.state.facts())
            if (fact.output() != null) receipts.output(fact.output(), turn.session);
        for (var review : turn.state.reviews().values()) receipts.inspect(review, turn.session);
        if (request.continueStepId() != null) {
            var step = turn.state
                .steps()
                .stream()
                .filter(item -> item.stepId().equals(request.continueStepId()))
                .findFirst();
            if (
                request.selectedReviewId() != null ||
                turn.state.pendingQuestion() != null ||
                step.isEmpty() ||
                !(step.get().status() == StepStatus.READY) ||
                turn.state.reviews().containsKey(request.continueStepId()) ||
                step
                    .get()
                    .dependsOn()
                    .stream()
                    .anyMatch(id -> !(turn.state.step(id).status() == StepStatus.SUCCEEDED))
            ) {
                throw conflict("STEP_NOT_CONTINUABLE");
            }
            turn.selectedStep = request.continueStepId();
            return IntentTurnNode.PREPARE;
        }
        var answered = turn.token.answeredQuestion();
        if (
            request.replyToQuestionId() != null &&
            answered != null &&
            answered.stepId() != null &&
            turn.state.step(answered.stepId()).status() == StepStatus.WAITING_INPUT
        ) {
            turn.selectedStep = answered.stepId();
            turn.allowReplan = true;
            return IntentTurnNode.PREPARE;
        }
        return IntentTurnNode.PLAN;
    }

    private IntentTurnNode plan(IntentTurn turn) {
        return decisions.apply(
            turn,
            models.plan(
                journal.input(turn, Map.of()),
                turn.session,
                turn.replanning ? turn.token.replanCallId() : turn.token.primaryCallId()
            ),
            !turn.replanning
        );
    }

    private IntentTurnNode step(IntentTurn turn) {
        if (
            runtime
                .consultation()
                .run(journal.input(turn, turn.resolved), turn.selectedStep, turn.session, false)
        ) {
            turn.reply = AssistantMessages.THE_SPECIALIST_NEEDS_CLARIFICATION.text();
            return IntentTurnNode.FINISH;
        }
        journal.ensureCurrent(turn);
        turn.response = models.step(
            journal.input(turn, turn.resolved),
            turn.session,
            turn.stable("step:" + turn.selectedStep)
        );
        journal.ensureCurrent(turn);
        graph.validateStepResponse(turn.response);
        return IntentTurnNode.ACCEPT;
    }

    private IntentTurnNode repair(IntentTurn turn) {
        turn.repaired = true;
        var rejected = (AssistantProtocol.StepResponsePrepared) turn.response;
        turn.response = models.repair(
            journal.input(turn, turn.resolved),
            turn.session,
            turn.stable("repair:" + turn.selectedStep),
            turn.preparationFailure.diagnostic(),
            rejected.command()
        );
        journal.ensureCurrent(turn);
        graph.validateStepResponse(turn.response);
        return IntentTurnNode.ACCEPT;
    }

    private IntentTurnNode acceptStep(IntentTurn turn) {
        var loaders =
            turn.response instanceof AssistantProtocol.StepResponseNeedContext
                ? graph
                      .skill(
                          turn.state,
                          turn.selectedStep,
                          turn.skills.authorized(),
                          turn.skills.capabilities()
                      )
                      .loaderIds()
                : Set.<String>of();
        var decision = IntentStepTransitions.accept(
            turn.state,
            turn.selectedStep,
            turn.response,
            turn.allowReplan,
            turn.repaired,
            Set.copyOf(loaders),
            () ->
                runtime
                    .consultation()
                    .run(journal.input(turn, turn.resolved), turn.selectedStep, turn.session, true),
            question -> turn.question(turn.selectedStep, question)
        );
        turn.state = decision.state();
        if (decision.reply() != null) turn.reply = decision.reply();
        if (decision.replan()) {
            turn.replanning = true;
            turn.allowReplan = false;
        }
        return decision.route();
    }

    private void requireEngine(IntentPlans.State state) {
        var execution = state.execution();
        if (execution == null) throw conflict("GRAPH_ENGINE_MIGRATION_REQUIRED");
        if (
            !runtime.runner().engine().equals(execution.engine()) ||
            !runtime.runner().version().equals(execution.definition())
        ) {
            throw conflict("GRAPH_ENGINE_VERSION_CHANGED");
        }
    }

    private void requireEngineOrStoredReplay(
        IntentPlans.State state,
        OrchestrationPorts.Session session,
        UUID requestId
    ) {
        try {
            requireEngine(state);
        } catch (IntentPlans.Rejected incompatible) {
            // begin still checks the exact stored request digest and can only replay it.
            // A different engine must not block model-free reads of an existing request.
            try {
                store.request(session.owner(), state.planId(), requestId);
            } catch (IntentPlans.Rejected missing) {
                if (missing.kind() == FailureKind.NOT_FOUND) throw incompatible;
                throw missing;
            }
        }
    }

    private void importResources(IntentTurn turn) {
        var events = store.resources(
            turn.session.owner(),
            turn.state.conversationId(),
            INITIAL_RESOURCE_CURSOR,
            RESOURCE_CONTEXT_PAGE_SIZE
        );
        if (
            events.size() == RESOURCE_CONTEXT_PAGE_SIZE &&
            !store
                .resources(
                    turn.session.owner(),
                    turn.state.conversationId(),
                    events.getLast().sequence(),
                    RESOURCE_OVERFLOW_PROBE_SIZE
                )
                .isEmpty()
        ) throw reject("RESOURCE_CONTEXT_REQUIRES_NARROWING");
        var facts = new ArrayList<>(turn.state.facts());
        for (var event : events)
            if (facts.stream().noneMatch(item -> item.fact().factId().equals(event.factId()))) {
                facts.add(
                    inputs.fact(
                        event.output(),
                        event.factId(),
                        event.sourceMessageId().toString(),
                        turn.session
                    )
                );
            }
        var focus = turn.state.focus();
        if (focus.origin() == FocusOrigin.NONE && !events.isEmpty()) {
            String device = null;
            String dashboard = null;
            for (var event : events) {
                if (event.output().resourceKind() == PlanningResourceKind.DEVICE) device =
                    event.factId();
                if (event.output().resourceKind() == PlanningResourceKind.DASHBOARD) dashboard =
                    event.factId();
            }
            if (device != null || dashboard != null) focus = new Focus(
                device,
                dashboard,
                null,
                null,
                FocusOrigin.RECENT_RESULT
            );
        }
        turn.state = turn.state.revise(
            turn.state.revision(),
            turn.state.status(),
            turn.state.steps(),
            turn.state.goals(),
            facts,
            turn.state.pendingQuestion(),
            focus,
            turn.state.skills(),
            turn.state.reviews(),
            turn.state.outputs()
        );
    }

    private IntentPlans.State seed(
        UUID conversation,
        UUID id,
        String policy,
        String policyVersion
    ) {
        return new IntentPlans.State(
            id,
            conversation,
            IntentPlans.INITIAL_REVISION,
            PlanStatus.ACTIVE,
            List.of(),
            List.of(),
            List.of(),
            null,
            new Focus(null, null, null, null, FocusOrigin.NONE),
            Map.of(),
            Map.of(),
            Map.of(),
            policy,
            policyVersion,
            runtime.clock().instant().plus(runtime.expiry()),
            List.of(),
            new IntentPlans.GraphExecution(
                runtime.runner().engine(),
                runtime.runner().version(),
                null,
                null,
                "idle",
                IntentTurnNode.AUTHORIZE.id(),
                Map.of()
            )
        );
    }

    private String json(Object value) {
        try {
            return runtime.mapper().writeValueAsString(value);
        } catch (JsonProcessingException invalid) {
            throw reject("REQUEST_ENCODING");
        }
    }
}

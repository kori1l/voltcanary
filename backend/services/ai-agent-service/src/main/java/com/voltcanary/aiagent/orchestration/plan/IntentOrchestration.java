package com.voltcanary.aiagent.orchestration.plan;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.conflict;
import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.reject;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Focus;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.PendingQuestion;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.PlannerResponse;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.StepResponse;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.TurnSubmit;
import com.voltcanary.aiagent.orchestration.contract.GoalDisposition;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.port.AssistantTraceRecorder;
import com.voltcanary.aiagent.service.PlanningInputGuard;
import com.voltcanary.aiagent.trace.AssistantTrace;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Domain node handlers. The injected library runner owns traversal; generation stays opt-in. */
public final class IntentOrchestration {

    private static final int UNAMBIGUOUS_DASHBOARD_NAME_COUNT = 1;
    private static final int MAX_DASHBOARD_NAME_CHARACTERS = 80;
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
        OrchestrationPorts.QuestionChoices choices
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
                (question, token, step, session) -> question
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
    private final OrchestrationPorts.CommandReviews compiler;
    private final OrchestrationPorts.Receipts receipts;
    private final IntentReviewLifecycle lifecycle;
    private final ConfirmedInputs inputs;
    private final Runtime runtime;
    private com.voltcanary.aiagent.orchestration.routing.AttemptLedger admissions;

    public IntentOrchestration meter(
        com.voltcanary.aiagent.orchestration.routing.AttemptLedger ledger
    ) {
        this.admissions = java.util.Objects.requireNonNull(ledger);
        return this;
    }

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
        this.compiler = compiler;
        this.receipts = receipts;
        this.lifecycle = new IntentReviewLifecycle(receipts);
        this.inputs = new ConfirmedInputs(receipts);
        this.runtime = runtime;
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
        var work = new Work(claim.token(), claim.state(), session, skills);
        try (
            var trace = AssistantTrace.open(runtime.traces(), correlation(work));
            var turn = AssistantTrace.start("TURN", Map.of("planId", seed.planId()))
        ) {
            if (
                request.replyToQuestionId() != null &&
                (work.token.answeredQuestion() == null ||
                    !work.token.answeredQuestion().questionId().equals(request.replyToQuestionId()))
            ) throw conflict("QUESTION_CHANGED");
            if (
                Set.of(PlanStatus.CANCELLED, PlanStatus.EXPIRED, PlanStatus.SUCCEEDED).contains(
                    work.state.status()
                ) &&
                !work.state.steps().isEmpty()
            ) throw conflict("TERMINAL_PLAN_REQUIRES_NEW_PLAN");
            if (admissions != null) admissions.accepted(
                new com.voltcanary.aiagent.orchestration.routing.AttemptLedger.Turn(
                    session.owner(),
                    conversation,
                    seed.planId(),
                    UUID.fromString(request.requestId())
                ),
                com.voltcanary.aiagent.orchestration.contract.SkillRegistry.digest(json(request))
            );
            run(work, request);
            turn.success(Map.of("status", work.state.status()));
        } catch (RuntimeException failure) {
            fail(work, failure);
            if (failure instanceof com.voltcanary.common.web.UsageDenied denied) throw denied;
        }
        return work.state;
    }

    private String decide(Work work, PlannerResponse decision, boolean prepare) {
        ensureCurrent(work);
        runtime.validator().validate("plannerResponse", runtime.mapper().valueToTree(decision));
        switch (decision.decision()) {
            case PLAN, AMEND -> {
                var previousReviews = work.state.reviews();
                work.state = graph.apply(
                    work.state,
                    decision,
                    store.sourceMessages(work.session.owner(), work.state.conversationId()),
                    store
                        .latestInput(work.session.owner(), work.state.planId())
                        .messageId()
                        .toString(),
                    true,
                    work.skills.authorized(),
                    work.skills.capabilities()
                );
                previousReviews.forEach((id, review) -> {
                    if (!work.state.reviews().containsKey(id)) receipts.invalidate(
                        review,
                        work.session
                    );
                });
                if (prepare) {
                    var ready = work.state
                        .steps()
                        .stream()
                        .filter(step -> step.status() == StepStatus.READY)
                        .findFirst();
                    if (ready.isPresent()) {
                        work.selectedStep = ready.get().stepId();
                        return "prepare";
                    }
                }
                work.reply = decision.explanation();
            }
            case CONTINUE -> {
                var step = work.state.step(decision.targetStepId());
                if (
                    !Set.of(
                        StepStatus.READY,
                        StepStatus.WAITING_INPUT,
                        StepStatus.WAITING_CONFIRMATION
                    ).contains(step.status())
                ) throw reject("STEP_NOT_CONTINUABLE");
                if (prepare) {
                    work.selectedStep = step.stepId();
                    return "prepare";
                }
                work.reply = decision.explanation();
            }
            case ASK -> {
                if (!decision.proposedGoals().isEmpty()) {
                    var goals = new ArrayList<>(work.state.goals());
                    var sources = store.sourceMessages(
                        work.session.owner(),
                        work.state.conversationId()
                    );
                    for (var goal : decision.proposedGoals()) {
                        if (
                            !sources.contains(goal.sourceMessageId()) ||
                            goals.stream().anyMatch(old -> old.goalId().equals(goal.goalId()))
                        ) throw reject("GOAL_PROVENANCE_OR_ID");
                        goals.add(
                            new AssistantProtocol.Goal(
                                goal.goalId(),
                                goal.sourceMessageId(),
                                goal.text(),
                                GoalDisposition.PENDING,
                                null
                            )
                        );
                    }
                    work.state = work.state.revise(
                        work.state.revision(),
                        work.state.status(),
                        work.state.steps(),
                        goals,
                        work.state.facts(),
                        work.state.pendingQuestion(),
                        work.state.focus(),
                        work.state.skills(),
                        work.state.reviews(),
                        work.state.outputs()
                    );
                }
                work.state = work.state.revise(
                    work.state.revision(),
                    PlanStatus.WAITING_INPUT,
                    work.state.steps(),
                    work.state.goals(),
                    work.state.facts(),
                    question(work, null, decision.question()),
                    work.state.focus(),
                    work.state.skills(),
                    work.state.reviews(),
                    work.state.outputs()
                );
                work.reply = decision.question().text();
            }
            case GREETING -> {
                if (
                    work.state.steps().isEmpty() &&
                    work.state.goals().isEmpty() &&
                    work.state.pendingQuestion() == null
                ) work.state = work.state.revise(
                    work.state.revision(),
                    PlanStatus.SUCCEEDED,
                    work.state.steps(),
                    work.state.goals(),
                    work.state.facts(),
                    null,
                    work.state.focus(),
                    work.state.skills(),
                    work.state.reviews(),
                    work.state.outputs()
                );
                work.reply = decision.explanation();
            }
            case TARGET_UNRESOLVED, UNSUPPORTED -> {
                work.state = work.state.revise(
                    work.state.revision(),
                    PlanStatus.FAILED,
                    work.state.steps(),
                    work.state.goals(),
                    work.state.facts(),
                    null,
                    work.state.focus(),
                    work.state.skills(),
                    work.state.reviews(),
                    work.state.outputs()
                );
                work.reply = decision.explanation();
            }
            default -> throw reject("UNKNOWN_PLANNER_DECISION");
        }
        return "finish";
    }

    private String prepare(Work work) {
        String stepId = work.selectedStep;
        // Keep the accepted immutable review while preparing a candidate. PREPARING/FAILED
        // cannot be confirmed; the durable store retires a replaced review atomically.
        var resolved = new java.util.LinkedHashMap<>(
            inputs.resolve(work.state, stepId, work.session)
        );
        boolean refinement =
            work.state.reviews().containsKey(stepId) ||
            runtime
                .validator()
                .parse(
                    store.request(work.session.owner(), work.state.planId(), work.token.requestId())
                )
                .hasNonNull("selectedReviewId");
        if (refinement) {
            // Initial planner literals are proposals, not current values of an accepted review.
            // Receipt/fact and dependency bindings remain mandatory and are never discarded.
            for (var parameter : work.state.step(stepId).inputs()) {
                if (
                    parameter.binding() instanceof AssistantProtocol.BindingLiteral
                ) resolved.remove(parameter.field());
            }
        }
        var old = work.state.step(stepId);
        work.state = IntentPlans.replace(
            work.state,
            IntentPlans.step(old, StepStatus.PREPARING, old.reviewId(), old.receiptId(), null),
            PlanStatus.ACTIVE,
            work.state.pendingQuestion()
        ).contextRequests(List.of());
        work.resolved = Map.copyOf(resolved);
        return "step";
    }

    private String acceptStep(Work work) {
        var loaders =
            work.response instanceof AssistantProtocol.StepResponseNeedContext
                ? graph
                      .skill(
                          work.state,
                          work.selectedStep,
                          work.skills.authorized(),
                          work.skills.capabilities()
                      )
                      .loaderIds()
                : java.util.Set.<String>of();
        var decision = IntentStepTransitions.accept(
            work.state,
            work.selectedStep,
            work.response,
            work.allowReplan,
            work.repaired,
            java.util.Set.copyOf(loaders),
            () ->
                runtime
                    .consultation()
                    .run(modelInput(work, work.resolved), work.selectedStep, work.session, true),
            question -> question(work, work.selectedStep, question)
        );
        work.state = decision.state();
        if (decision.reply() != null) work.reply = decision.reply();
        if (decision.replan()) {
            work.replanning = true;
            work.allowReplan = false;
        }
        return decision.route();
    }

    private void run(Work work, TurnSubmit request) {
        var nodes = List.of(
            node(
                work,
                "authorize",
                () -> {
                    importResources(work);
                    for (var fact : work.state.facts())
                        if (fact.output() != null) receipts.output(fact.output(), work.session);
                    for (var review : work.state.reviews().values())
                        receipts.inspect(review, work.session);
                    if (request.continueStepId() != null) {
                        var step = work.state
                            .steps()
                            .stream()
                            .filter(item -> item.stepId().equals(request.continueStepId()))
                            .findFirst();
                        if (
                            request.selectedReviewId() != null ||
                            work.state.pendingQuestion() != null ||
                            step.isEmpty() ||
                            !(step.get().status() == StepStatus.READY) ||
                            work.state.reviews().containsKey(request.continueStepId()) ||
                            step
                                .get()
                                .dependsOn()
                                .stream()
                                .anyMatch(
                                    id -> !(work.state.step(id).status() == StepStatus.SUCCEEDED)
                                )
                        ) {
                            throw conflict("STEP_NOT_CONTINUABLE");
                        }
                        work.selectedStep = request.continueStepId();
                        return "prepare";
                    }
                    var answered = work.token.answeredQuestion();
                    if (
                        request.replyToQuestionId() != null &&
                        answered != null &&
                        answered.stepId() != null &&
                        work.state.step(answered.stepId()).status() == StepStatus.WAITING_INPUT
                    ) {
                        work.selectedStep = answered.stepId();
                        work.allowReplan = true;
                        return "prepare";
                    }
                    return "plan";
                },
                "prepare",
                "plan"
            ),
            node(
                work,
                "plan",
                () ->
                    decide(
                        work,
                        models.plan(
                            modelInput(work, Map.of()),
                            work.session,
                            work.replanning ? work.token.replanCallId() : work.token.primaryCallId()
                        ),
                        !work.replanning
                    ),
                "prepare",
                "finish"
            ),
            node(
                work,
                "prepare",
                () -> {
                    String route = prepare(work);
                    var step = work.state.step(work.selectedStep);
                    if (
                        step.intentId().equals("CREATE_DASHBOARD") &&
                        !work.state.reviews().containsKey(step.stepId())
                    ) {
                        var names = request
                            .selection()
                            .stream()
                            .filter(item -> "name".equals(item.field()))
                            .toList();
                        if (names.size() > UNAMBIGUOUS_DASHBOARD_NAME_COUNT) throw reject(
                            "AMBIGUOUS_DASHBOARD_NAME"
                        );
                        if (!names.isEmpty()) {
                            String name = names.getFirst().ref();
                            if (
                                name.isBlank() || name.length() > MAX_DASHBOARD_NAME_CHARACTERS
                            ) throw reject("REQUIREMENT_NAME_INVALID");
                            var resolved = new java.util.LinkedHashMap<>(work.resolved);
                            var supplied = runtime.mapper().getNodeFactory().textNode(name);
                            var bound = resolved.putIfAbsent("name", supplied);
                            if (bound != null && !supplied.equals(bound)) throw conflict(
                                "DASHBOARD_NAME_BINDING_CHANGED"
                            );
                            work.resolved = Map.copyOf(resolved);
                        }
                    }
                    return route;
                },
                "step"
            ),
            node(
                work,
                "step",
                () -> {
                    if (
                        runtime
                            .consultation()
                            .run(
                                modelInput(work, work.resolved),
                                work.selectedStep,
                                work.session,
                                false
                            )
                    ) {
                        work.reply = AssistantMessages.THE_SPECIALIST_NEEDS_CLARIFICATION.text();
                        return "finish";
                    }
                    ensureCurrent(work);
                    work.response = models.step(
                        modelInput(work, work.resolved),
                        work.session,
                        stable(work.token.requestId(), "step:" + work.selectedStep)
                    );
                    ensureCurrent(work);
                    graph.validateStepResponse(work.response);
                    return "accept";
                },
                "accept",
                "finish"
            ),
            node(work, "accept", () -> acceptStep(work), "plan", "compile", "finish"),
            node(work, "compile", () -> compile(work), "repair", "finish"),
            node(
                work,
                "repair",
                () -> {
                    work.repaired = true;
                    var rejected = (AssistantProtocol.StepResponsePrepared) work.response;
                    work.response = models.repair(
                        modelInput(work, work.resolved),
                        work.session,
                        stable(work.token.requestId(), "repair:" + work.selectedStep),
                        work.preparationFailure.diagnostic(),
                        rejected.command()
                    );
                    ensureCurrent(work);
                    graph.validateStepResponse(work.response);
                    return "accept";
                },
                "accept"
            ),
            node(work, "finish", () -> AgentGraphRunner.END, AgentGraphRunner.END)
        );
        runtime.runner().run(
            "authorize",
            nodes,
            work.state.planId() + ":" + work.token.requestId(),
            new AgentGraphRunner.Persistence() {
                @Override
                public java.util.Optional<AgentGraphRunner.Checkpoint> load() {
                    var saved = work.state.execution();
                    if (
                        !work.token.requestId().toString().equals(saved.requestId())
                    ) return java.util.Optional.empty();
                    return java.util.Optional.of(
                        new AgentGraphRunner.Checkpoint(
                            saved.checkpointId(),
                            saved.node(),
                            saved.next(),
                            saved.values()
                        )
                    );
                }

                @Override
                public void save(AgentGraphRunner.Checkpoint position) {
                    ensureCurrent(work);
                    work.state = work.state.execution(
                        new IntentPlans.GraphExecution(
                            runtime.runner().engine(),
                            runtime.runner().version(),
                            work.token.requestId().toString(),
                            position.id(),
                            position.node(),
                            position.next(),
                            position.values()
                        )
                    );
                    if (position.next().equals(AgentGraphRunner.END)) finish(work, work.reply);
                    else checkpoint(work);
                }
            }
        );
        if (!work.finished) throw reject("GRAPH_TURN_NOT_COMMITTED");
    }

    private AgentGraphRunner.Node node(
        Work work,
        String name,
        java.util.function.Supplier<String> action,
        String... targets
    ) {
        return new AgentGraphRunner.Node(
            name,
            () -> {
                ensureCurrent(work);
                return action.get();
            },
            Set.of(targets)
        );
    }

    private String compile(Work work) {
        var prepared = (AssistantProtocol.StepResponsePrepared) work.response;
        var skill = graph.skill(
            work.state,
            work.selectedStep,
            work.skills.authorized(),
            work.skills.capabilities()
        );
        graph.validateCommand(
            skill,
            prepared.command(),
            work.skills.authorized(),
            work.skills.capabilities()
        );
        OrchestrationPorts.Prepared review;
        try {
            review = compiler.prepare(
                modelInput(work, work.resolved),
                skill,
                prepared.command(),
                work.session
            );
        } catch (DeviceReviewBlocked blocked) {
            return blockDeviceReview(work, blocked);
        } catch (StepPreparationFailure failure) {
            if (
                work.repaired || !models.automaticCorrections() || !failure.diagnostic().retriable()
            ) throw failure;
            var diagnostic = failure.diagnostic();
            try {
                runtime
                    .traces()
                    .append(
                        correlation(work),
                        stable(work.token.requestId(), "step:" + work.selectedStep),
                        "PREPARATION",
                        "FAILED",
                        diagnostic.code(),
                        null,
                        Map.of(
                            "stepId",
                            work.selectedStep,
                            "category",
                            diagnostic.category(),
                            "recoveryScheduled",
                            true
                        )
                    );
            } catch (RuntimeException traceFailure) {
                // Trace availability does not authorize a replay or change the recovery decision.
            }
            work.preparationFailure = failure;
            return "repair";
        }
        ensureCurrent(work);
        work.state = lifecycle.attach(work.state, work.selectedStep, skill, review, work.session);
        work.reply = reply(review.refinement(), prepared.explanation());
        return "finish";
    }

    /** Checked differences describe an edit. The model's own text is only a labelled comment. */
    private static String reply(OrchestrationPorts.Refinement refinement, String explanation) {
        if (refinement == null || refinement.summary() == null) return explanation;
        return (
            refinement.summary() +
            "\n\n" +
            AssistantMessages.REFINEMENT_MODEL_COMMENT.text().formatted(explanation)
        );
    }

    private String blockDeviceReview(Work work, DeviceReviewBlocked blocked) {
        ensureCurrent(work);
        var current = work.state.step(work.selectedStep);
        var reviews = new java.util.HashMap<>(work.state.reviews());
        var replaced = reviews.remove(current.stepId());
        if (replaced != null) receipts.invalidate(replaced, work.session);
        var outputs = new java.util.HashMap<>(work.state.outputs());
        outputs.remove(current.stepId());
        work.reply = blocked.reply();
        var diagnostic = new AssistantProtocol.Diagnostic(
            DeviceReviewBlocked.DIAGNOSTIC_CATEGORY,
            blocked.reason().name(),
            work.reply,
            List.of(),
            false
        );
        AssistantTrace.event(
            "PREPARATION",
            "OBSERVED",
            blocked.reason().name(),
            Map.of("stepId", current.stepId(), "existingDeviceCount", blocked.devices().size())
        );
        var step = new AssistantProtocol.StepState(
            current.stepId(),
            current.intentId(),
            current.skillVersion(),
            current.schemaVersion(),
            current.revision() + 1,
            current.dependsOn(),
            current.inputs(),
            current.goalIds(),
            StepStatus.WAITING_INPUT,
            null,
            null,
            diagnostic,
            blocked.devices()
        );
        var pending = blocked.devices().isEmpty()
            ? question(
                  work,
                  current.stepId(),
                  new AssistantProtocol.Question(
                      work.reply,
                      List.of(blocked.questionField()),
                      List.of()
                  )
              )
            : null;
        var status = pending == null ? PlanStatus.PAUSED : PlanStatus.WAITING_INPUT;
        var next = IntentPlans.replace(work.state, step, status, pending);
        var focus = next.focus();
        if (current.stepId().equals(focus.stepId())) {
            focus = new Focus(focus.deviceRef(), focus.dashboardRef(), null, null, focus.origin());
        }
        work.state = next.revise(
            next.revision(),
            next.status(),
            next.steps(),
            next.goals(),
            next.facts(),
            pending,
            focus,
            next.skills(),
            reviews,
            outputs
        );
        return "finish";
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
                if (
                    missing.status() == org.springframework.http.HttpStatus.NOT_FOUND.value()
                ) throw incompatible;
                throw missing;
            }
        }
    }

    private void importResources(Work work) {
        var events = store.resources(
            work.session.owner(),
            work.state.conversationId(),
            INITIAL_RESOURCE_CURSOR,
            RESOURCE_CONTEXT_PAGE_SIZE
        );
        if (
            events.size() == RESOURCE_CONTEXT_PAGE_SIZE &&
            !store
                .resources(
                    work.session.owner(),
                    work.state.conversationId(),
                    events.getLast().sequence(),
                    RESOURCE_OVERFLOW_PROBE_SIZE
                )
                .isEmpty()
        ) throw reject("RESOURCE_CONTEXT_REQUIRES_NARROWING");
        var facts = new ArrayList<>(work.state.facts());
        for (var event : events)
            if (facts.stream().noneMatch(item -> item.fact().factId().equals(event.factId()))) {
                facts.add(
                    inputs.fact(
                        event.output(),
                        event.factId(),
                        event.sourceMessageId().toString(),
                        work.session
                    )
                );
            }
        var focus = work.state.focus();
        if (
            focus.origin() == com.voltcanary.aiagent.orchestration.contract.FocusOrigin.NONE &&
            !events.isEmpty()
        ) {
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
                com.voltcanary.aiagent.orchestration.contract.FocusOrigin.RECENT_RESULT
            );
        }
        work.state = work.state.revise(
            work.state.revision(),
            work.state.status(),
            work.state.steps(),
            work.state.goals(),
            facts,
            work.state.pendingQuestion(),
            focus,
            work.state.skills(),
            work.state.reviews(),
            work.state.outputs()
        );
    }

    private IntentPlans.ModelInput modelInput(
        Work work,
        Map<String, com.fasterxml.jackson.databind.JsonNode> resolved
    ) {
        return new IntentPlans.ModelInput(
            work.token,
            work.state,
            resolved,
            store.latestInput(work.session.owner(), work.state.planId())
        );
    }

    private PendingQuestion question(Work work, String step, AssistantProtocol.Question question) {
        return new PendingQuestion(
            stable(work.token.requestId(), "question").toString(),
            stable(work.token.requestId(), "REPLY").toString(),
            step,
            work.state.revision() + 1,
            runtime.choices().present(question, work.token, step, work.session)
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
            new Focus(
                null,
                null,
                null,
                null,
                com.voltcanary.aiagent.orchestration.contract.FocusOrigin.NONE
            ),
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
                "authorize",
                Map.of()
            )
        );
    }

    private void checkpoint(Work work) {
        work.state = store.commit(work.token, work.state, null, false);
        work.token = token(work.token, work.state.revision());
    }

    private void ensureCurrent(Work work) {
        var state = store.read(work.session.owner(), work.state.planId());
        if (
            state.revision() != work.token.revision() || state.status() == PlanStatus.CANCELLED
        ) throw conflict("LATE_OR_CANCELLED_MODEL_RESULT");
    }

    private void finish(Work work, String reply) {
        if (reply == null) throw reject("GRAPH_REPLY_MISSING");
        work.state = store.commit(work.token, work.state, reply, true);
        work.finished = true;
    }

    private void fail(Work work, RuntimeException failure) {
        if (work.finished) throw failure;
        if (
            failure instanceof IntentPlans.Rejected rejected &&
            rejected.status() == org.springframework.http.HttpStatus.CONFLICT.value()
        ) {
            var current = store.read(work.session.owner(), work.state.planId());
            if (current.revision() == work.token.revision()) work.state = store.commit(
                work.token,
                current,
                AssistantMessages.REQUEST_REJECTED_STATE_OR_CONFIRMATION_CHANGED.text(),
                true
            );
            else work.state = current;
            throw rejected;
        }
        var resolved = IntentPreparationFailures.resolve(
            work.token,
            work.state,
            work.selectedStep,
            failure,
            runtime.traces(),
            correlation(work)
        );
        work.state = resolved.state();
        finish(work, resolved.reply());
    }

    private AssistantTraceRecorder.Correlation correlation(Work work) {
        return new AssistantTraceRecorder.Correlation(
            work.session.owner(),
            work.state.conversationId(),
            work.token.messageId(),
            work.token.requestId(),
            work.token.requestId()
        );
    }

    private String json(Object value) {
        try {
            return runtime.mapper().writeValueAsString(value);
        } catch (com.fasterxml.jackson.core.JsonProcessingException invalid) {
            throw reject("REQUEST_ENCODING");
        }
    }

    private static UUID stable(UUID request, String suffix) {
        return UUID.nameUUIDFromBytes((request + ":" + suffix).getBytes(StandardCharsets.UTF_8));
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

    private static final class Work {

        private IntentPlans.Token token;
        private IntentPlans.State state;
        private final OrchestrationPorts.Session session;
        private final Skills skills;
        private String selectedStep;
        private boolean finished;
        private String reply;
        private boolean allowReplan;
        private boolean replanning;
        private boolean repaired;
        private Map<String, com.fasterxml.jackson.databind.JsonNode> resolved = Map.of();
        private StepResponse response;
        private StepPreparationFailure preparationFailure;

        private Work(
            IntentPlans.Token token,
            IntentPlans.State state,
            OrchestrationPorts.Session session,
            Skills skills
        ) {
            this.token = token;
            this.state = state;
            this.session = session;
            this.skills = skills;
        }
    }
}

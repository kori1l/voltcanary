package com.voltcanary.aiagent.orchestration.collaboration;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.RoutingPolicy;
import com.voltcanary.aiagent.orchestration.contract.ModelCallPhase;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.plan.AgentGraphRunner;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import com.voltcanary.aiagent.orchestration.routing.ModelRouting;
import com.voltcanary.aiagent.orchestration.routing.RoutedModelCalls;
import com.voltcanary.aiagent.port.AssistantTraceRecorder;
import com.voltcanary.common.business.failure.FailureKind;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Executes one durable task inside a native library subgraph, only during an authorized root turn. */
@RequiredArgsConstructor
public final class ConsultationWorker {

    private static final int MAX_EXCHANGES = 2;
    private static final Duration ASSIGNMENT_LEASE = Duration.ofSeconds(120);

    private enum Node {
        AUTHORIZE,
        SPECIALIST,
        CLAIM,
        GUARD,
        EXCHANGE,
        ACCEPT;

        private String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public record Evidence(
        Map<UUID, String> versions,
        Map<UUID, JsonNode> inputs,
        Set<UUID> references,
        String authorityEpoch
    ) {
        public Evidence {
            versions = Map.copyOf(versions);
            inputs = Requirements.copy(inputs);
            references = Set.copyOf(references);
            if (authorityEpoch == null || authorityEpoch.isBlank()) {
                throw Requirements.invalid("CONSULTATION_AUTHORITY_REQUIRED");
            }
        }

        @Override
        public Map<UUID, JsonNode> inputs() {
            return Requirements.copy(inputs);
        }
    }

    @FunctionalInterface
    public interface Authority {
        /** Revalidates the live user/account and every requested artifact; no transferable credentials in the result. */
        Evidence current(IntentPlans.Token turn, Consultations.Task task);
    }

    @FunctionalInterface
    public interface ContextReader {
        /** Returns an authorized, validated loader result, or null while data is unavailable. */
        JsonNode read(Consultations.Task task, JsonNode request);
    }

    public record Route(
        JsonNode policy,
        RoutedModelCalls.Selection selection,
        ModelRouting.Availability availability,
        AssistantTraceRecorder.Correlation correlation,
        RoutedModelCalls.WireAdapter adapter
    ) {
        public Route {
            policy = policy.deepCopy();
        }

        @Override
        public JsonNode policy() {
            return policy.deepCopy();
        }
    }

    private final CollaborationStore store;
    private final ConsultationPolicy policy;
    private final ConsultationExchange exchange;
    private final AttemptLedger ledger;
    private final AgentGraphRunner graph;
    private final ProtocolValidator validator;
    private final Clock clock;

    public CollaborationStore.State run(
        IntentPlans.Token root,
        UUID taskId,
        long expectedTaskRevision,
        Authority authority,
        Route route
    ) {
        return run(root, taskId, expectedTaskRevision, authority, route, (task, request) -> null);
    }

    private CollaborationStore.State run(
        IntentPlans.Token root,
        UUID taskId,
        long expectedTaskRevision,
        Authority authority,
        Route route,
        ContextReader reader
    ) {
        if (
            route.selection().phase() != ModelCallPhase.CONSULT ||
            !route.correlation().owner().equals(root.owner()) ||
            !route.correlation().conversationId().equals(root.conversationId()) ||
            !route.correlation().messageId().equals(root.messageId()) ||
            !route.correlation().turnId().equals(root.requestId()) ||
            !route.correlation().requestId().equals(root.requestId())
        ) {
            throw new ModelRouting.Stop("CONSULTATION_TRACE_OR_PHASE_MISMATCH");
        }
        var turn = new AttemptLedger.Turn(
            root.owner(),
            root.conversationId(),
            root.planId(),
            root.requestId()
        );
        var context = new Run(root, taskId, expectedTaskRevision, authority, route, turn, reader);
        var specialist = new AgentGraphRunner.Graph(
            Node.CLAIM.id(),
            List.of(
                new AgentGraphRunner.Node(
                    Node.CLAIM.id(),
                    context::claim,
                    Set.of(Node.GUARD.id(), AgentGraphRunner.END)
                ),
                new AgentGraphRunner.Node(
                    Node.GUARD.id(),
                    context::guard,
                    Set.of(Node.EXCHANGE.id(), AgentGraphRunner.END)
                ),
                new AgentGraphRunner.Node(
                    Node.EXCHANGE.id(),
                    context::exchange,
                    Set.of(Node.ACCEPT.id(), AgentGraphRunner.END)
                ),
                new AgentGraphRunner.Node(
                    Node.ACCEPT.id(),
                    context::accept,
                    Set.of(AgentGraphRunner.END)
                )
            ),
            List.of()
        );
        graph.runTurn(
            new AgentGraphRunner.Graph(
                Node.AUTHORIZE.id(),
                List.of(
                    new AgentGraphRunner.Node(
                        Node.AUTHORIZE.id(),
                        context::authorize,
                        Set.of(Node.SPECIALIST.id(), AgentGraphRunner.END)
                    )
                ),
                List.of(
                    new AgentGraphRunner.Subgraph(
                        Node.SPECIALIST.id(),
                        specialist,
                        AgentGraphRunner.END
                    )
                )
            ),
            root.planId() + ":consult:" + taskId
        );
        return context.state;
    }

    /** Continue the persisted subtree during the current authorized root turn. */
    public CollaborationStore.State runSubtree(
        IntentPlans.Token root,
        UUID taskId,
        long expectedTaskRevision,
        Authority authority,
        Route route
    ) {
        return runSubtree(
            root,
            taskId,
            expectedTaskRevision,
            authority,
            route,
            (task, request) -> null
        );
    }

    public CollaborationStore.State runSubtree(
        IntentPlans.Token root,
        UUID taskId,
        long expectedTaskRevision,
        Authority authority,
        Route route,
        ContextReader reader
    ) {
        var state = run(root, taskId, expectedTaskRevision, authority, route, reader);
        var parent = state.consultations().tasks().get(taskId);
        if (
            parent.status() == Consultations.Status.WAITING_DATA &&
            parent.exchanges() < MAX_EXCHANGES &&
            parent.assignment().originatingTurnId().equals(root.requestId())
        ) {
            return run(root, taskId, parent.revision(), authority, route, reader);
        }
        if (parent.status() != Consultations.Status.WAITING_CHILD) {
            return state;
        }
        for (UUID childId : parent.children()) {
            var child = state.consultations().tasks().get(childId);
            if (!Consultations.TERMINAL.contains(child.status())) {
                state = run(root, childId, child.revision(), authority, route, reader);
            }
        }
        parent = state.consultations().tasks().get(taskId);
        return ConsultationPolicy.childrenComplete(state.consultations(), parent)
            ? run(root, taskId, parent.revision(), authority, route, reader)
            : state;
    }

    private final class Run {

        private final IntentPlans.Token root;
        private final UUID id;
        private final long expected;
        private final Authority authority;
        private final Route route;
        private final AttemptLedger.Turn turn;
        private CollaborationStore.State state;
        private Evidence evidence;
        private JsonNode response;
        private String prefix;
        private long claimRevision;
        private final ContextReader reader;
        private List<JsonNode> loaded = List.of();

        private Run(
            IntentPlans.Token root,
            UUID id,
            long expected,
            Authority authority,
            Route route,
            AttemptLedger.Turn turn,
            ContextReader reader
        ) {
            this.root = root;
            this.id = id;
            this.expected = expected;
            this.claimRevision = expected;
            this.authority = authority;
            this.route = route;
            this.turn = turn;
            this.reader = reader;
        }

        private Consultations.Task task() {
            var task = state.consultations().tasks().get(id);
            if (task == null) {
                throw new Requirements.Rejected(FailureKind.NOT_FOUND, "CONSULTATION_UNAVAILABLE");
            }
            return task;
        }

        private String authorize() {
            state = store.read(root.owner(), root.planId());
            evidence = authority.current(root, task());
            if (Consultations.TERMINAL.contains(task().status())) {
                return AgentGraphRunner.END;
            }
            if (task().status() == Consultations.Status.WAITING_USER && !wakeAfterAnswer()) {
                return AgentGraphRunner.END;
            }
            if (task().status() == Consultations.Status.WAITING_CHILD && !wakeAfterChildren()) {
                return AgentGraphRunner.END;
            }
            if (task().status() == Consultations.Status.WAITING_DATA && !wakeWithData()) {
                return AgentGraphRunner.END;
            }
            if (
                task().status() == Consultations.Status.QUEUED &&
                task().result() != null &&
                ConsultationOutcome.NEED_DATA.isOutcomeOf(task().result()) &&
                loaded.isEmpty() &&
                !loadData(task())
            ) {
                return AgentGraphRunner.END;
            }
            if (
                task().status() == Consultations.Status.RUNNING &&
                !root.requestId().equals(task().assignment().originatingTurnId())
            ) {
                expireEarlierAssignment();
                return AgentGraphRunner.END;
            }
            ledger.open(turn, validator.read("routingPolicy", route.policy(), RoutingPolicy.class));
            prefix = "worker:" + root.requestId() + ":" + id + ":" + claimRevision;
            return Node.SPECIALIST.id();
        }

        /** False while the user has not answered the question of this task. */
        private boolean wakeAfterAnswer() {
            var current = state;
            if (
                policy
                    .wakeAfterAnswer(current.consultations(), id, expected, current.requirements())
                    .equals(current.consultations())
            ) {
                return false;
            }
            String key = "answer-wake:" + id + ":" + expected;
            state = store.update(
                root,
                current.revision(),
                key,
                SkillRegistry.digest(key),
                (before, now) ->
                    new CollaborationStore.State(
                        before.revision() + 1,
                        before.requirements(),
                        policy.wakeAfterAnswer(
                            before.consultations(),
                            id,
                            expected,
                            before.requirements()
                        )
                    )
            );
            claimRevision = task().revision();
            return true;
        }

        private boolean wakeAfterChildren() {
            if (!ConsultationPolicy.childrenComplete(state.consultations(), task())) {
                return false;
            }
            String key = "children-wake:" + id + ":" + expected;
            wake(key);
            return true;
        }

        private boolean wakeWithData() {
            var task = task();
            if (task.revision() != expected || task.exchanges() >= MAX_EXCHANGES) {
                return false;
            }
            exchange.requireResponse(task, state.requirements(), evidence.references());
            if (!loadData(task)) {
                return false;
            }
            String key = "data-wake:" + id + ":" + expected;
            wake(key);
            return true;
        }

        private void wake(String key) {
            state = store.update(
                root,
                state.revision(),
                key,
                SkillRegistry.digest(key),
                (before, now) ->
                    new CollaborationStore.State(
                        before.revision() + 1,
                        before.requirements(),
                        policy.wake(before.consultations(), id, expected)
                    )
            );
            claimRevision = task().revision();
        }

        /** An assignment of an earlier turn blocks this one until its deadline has passed. */
        private void expireEarlierAssignment() {
            String key = "expire:" + root.requestId() + ":" + id + ":" + state.revision();
            state = store.update(
                root,
                state.revision(),
                key,
                SkillRegistry.digest(key),
                (before, now) -> {
                    var next = policy.expireAssignments(before.consultations(), now);
                    if (next.tasks().get(id).status() == Consultations.Status.RUNNING) {
                        throw Requirements.conflict("CONSULTATION_ALREADY_RUNNING");
                    }
                    return new CollaborationStore.State(
                        before.revision() + 1,
                        before.requirements(),
                        next
                    );
                }
            );
        }

        private boolean loadData(Consultations.Task task) {
            var results = exchange.load(task, reader);
            if (results.isEmpty()) {
                return false;
            }
            loaded = results.get();
            evidence = authority.current(root, task);
            return true;
        }

        private String claim() {
            long remaining = ledger.remainingTimeMillis(turn);
            var deadline = clock.instant().plusMillis(remaining);
            state = store.update(
                root,
                state.revision(),
                prefix + ":claim",
                SkillRegistry.digest(prefix + ":claim"),
                (before, now) ->
                    new CollaborationStore.State(
                        before.revision() + 1,
                        before.requirements(),
                        policy.claim(
                            before.consultations(),
                            id,
                            claimRevision,
                            before.requirements(),
                            root.requestId(),
                            evidence.versions(),
                            evidence.authorityEpoch(),
                            now,
                            deadline,
                            ASSIGNMENT_LEASE
                        )
                    )
            );
            return task().status() == Consultations.Status.RUNNING
                ? Node.GUARD.id()
                : AgentGraphRunner.END;
        }

        private String guard() {
            evidence = authority.current(root, task());
            var attempt = task().assignment().attemptId();
            state = store.update(
                root,
                state.revision(),
                prefix + ":guard:" + state.revision(),
                SkillRegistry.digest(
                    attempt +
                        ":guard:" +
                        evidence.authorityEpoch() +
                        ":" +
                        new TreeMap<>(evidence.versions())
                ),
                (before, now) ->
                    new CollaborationStore.State(
                        before.revision() + 1,
                        before.requirements(),
                        policy.checkCurrent(
                            before.consultations(),
                            id,
                            attempt,
                            before.requirements(),
                            evidence.versions(),
                            evidence.authorityEpoch(),
                            now
                        )
                    )
            );
            return task().status() == Consultations.Status.RUNNING
                ? Node.EXCHANGE.id()
                : AgentGraphRunner.END;
        }

        private String exchange() {
            var answer = exchange.consult(turn, route, state, task(), evidence, loaded);
            if (answer.isEmpty()) {
                return AgentGraphRunner.END;
            }
            response = answer.get();
            return Node.ACCEPT.id();
        }

        private String accept() {
            evidence = authority.current(root, task());
            var attempt = task().assignment().attemptId();
            // Re-read under the root fence, allowing unrelated requirements/task changes to rebase.
            state = store.read(root.owner(), root.planId());
            state = store.update(
                root,
                state.revision(),
                prefix + ":accept",
                SkillRegistry.digest(response.toString()),
                (before, now) -> {
                    var completed = policy.complete(
                        before.consultations(),
                        id,
                        attempt,
                        response,
                        before.requirements(),
                        evidence.versions(),
                        evidence.authorityEpoch(),
                        evidence.references(),
                        now
                    );
                    try {
                        completed = policy.admitDelegatedChildren(
                            completed,
                            id,
                            before.requirements(),
                            evidence.versions().keySet(),
                            evidence.authorityEpoch()
                        );
                    } catch (Requirements.Rejected rejected) {
                        completed = policy.complete(
                            before.consultations(),
                            id,
                            attempt,
                            exchange.failure(
                                task(),
                                rejected.getMessage(),
                                ConsultationRetry.NEVER
                            ),
                            before.requirements(),
                            evidence.versions(),
                            evidence.authorityEpoch(),
                            evidence.references(),
                            now
                        );
                    }
                    return new CollaborationStore.State(
                        before.revision() + 1,
                        before.requirements(),
                        completed
                    );
                }
            );
            return AgentGraphRunner.END;
        }
    }
}

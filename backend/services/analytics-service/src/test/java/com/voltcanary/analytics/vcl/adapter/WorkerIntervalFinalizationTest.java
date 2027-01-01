package com.voltcanary.analytics.vcl.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.RuleDeploymentState;
import com.voltcanary.analytics.vcl.RuleStartCheckpoint;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.analytics.vcl.VclIntervalUnionPlan;
import com.voltcanary.analytics.vcl.VclTimingPlan;
import com.voltcanary.analytics.vcl.VclWindowPlan;
import com.voltcanary.analytics.vcl.VclWindowSessionKernel;
import com.voltcanary.vcl.VclCompilation;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclParser;
import com.voltcanary.vcl.VclSourceCoverage;
import com.voltcanary.vcl.VclSourceCoverageStatus;
import com.voltcanary.vcl.VclSourceEventTimeBasis;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.invocation.InvocationOnMock;

/** Pins the order of owner calls and the stored bytes when a due interval window is finished. */
class WorkerIntervalFinalizationTest {

    private static final String TRANSCRIPTS = "/vcl/interval-finalization.txt";
    private static final String NODE = "node";
    private static final String SUBJECT = "{\"type\":\"TEXT\",\"value\":\"asset\"}";
    private static final String PLAN = "a".repeat(64);
    private static final String BUNDLE = "b".repeat(64);
    private static final String AGGREGATE_SUBJECT = "c".repeat(64);
    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
    private static final Duration ALLOWED_LATENESS = Duration.ofMinutes(1);
    private static final VclWindowPlan.Window WINDOW = new VclWindowPlan.Window(
        START,
        START.plus(Duration.ofMinutes(16))
    );
    private static final Instant DUE = WINDOW.endExclusive().plus(ALLOWED_LATENESS);
    private static final UUID GENERATION = id(1);
    private static final UUID EARLIER = id(2);
    private static final UUID BASIS = id(3);
    private static final UUID HOLDER = id(4);

    enum Operator {
        AGGREGATE,
        REFERENCED_AGGREGATE,
        INTERVAL,
        REFERENCED_INTERVAL;

        boolean aggregate() {
            return this == AGGREGATE || this == REFERENCED_AGGREGATE;
        }

        boolean referenced() {
            return this == REFERENCED_AGGREGATE || this == REFERENCED_INTERVAL;
        }
    }

    enum Predecessor {
        NONE,
        EARLY_MATCH,
        EARLY_WITHOUT_MATCH,
        FINAL_MATCH,
        FINAL_WITH_BASIS,
        FINAL_WITHOUT_MATCH,
        FINAL_WITH_REFERENCES,
        FINAL_OF_OTHER_WINDOW;

        boolean early() {
            return this == EARLY_MATCH || this == EARLY_WITHOUT_MATCH;
        }

        boolean terminal() {
            return this != NONE && !early();
        }
    }

    enum Proof {
        PREFIX,
        CLOSE,
        SOURCE_IDLE,
        SOURCE_BUSY,
        TOO_EARLY,
    }

    enum Verdict {
        MATCH,
        NO_MATCH,
        UNKNOWN,
    }

    enum Fault {
        NONE,
        PLAN,
        SUBJECT,
        TIMER,
        COVERAGE,
        INTENT,
    }

    record Scenario(
        Operator operator,
        int prefix,
        Predecessor predecessor,
        boolean subject,
        Proof proof,
        Verdict verdict,
        Fault fault
    ) {
        static Scenario of(String name) {
            var parts = name.split("/");
            return new Scenario(
                Operator.valueOf(parts[0]),
                Integer.parseInt(parts[1]),
                Predecessor.valueOf(parts[2]),
                parts[3].equals("SUBJECT"),
                Proof.valueOf(parts[4]),
                Verdict.valueOf(parts[5]),
                Fault.valueOf(parts[6])
            );
        }
    }

    private final CallTranscript transcript = new CallTranscript();
    private final JdbcKeyedStateStore store = transcript.collaborator(
        JdbcKeyedStateStore.class,
        "store"
    );
    private final SourceCaptureSnapshot journal = transcript.collaborator(
        SourceCaptureSnapshot.class,
        "journal"
    );
    private final RuleSnapshotMock compiled = RuleSnapshotMock.in(transcript);
    private final RuleCompilationSnapshot snapshot = compiled.snapshot();
    private final RuleJournalWindowBatch batch = transcript.collaborator(
        RuleJournalWindowBatch.class,
        "batch"
    );
    private final RulePreparedLookups lookups = transcript.collaborator(
        RulePreparedLookups.class,
        "lookups"
    );
    private final JournalWindowDecision decision = transcript.collaborator(
        JournalWindowDecision.class,
        "decision"
    );
    private final WorkerSourceCaptureSnapshots captures = transcript.collaborator(
        WorkerSourceCaptureSnapshots.class,
        "captures"
    );
    private final WorkerStartCheckpoints checkpoints = transcript.collaborator(
        WorkerStartCheckpoints.class,
        "checkpoints"
    );
    private final JdbcRuleDeployments deployments = transcript.collaborator(
        JdbcRuleDeployments.class,
        "deployments"
    );
    private final VclCompiler compiler = transcript.collaborator(VclCompiler.class, "compiler");
    private final VclCompilation compilation = transcript.collaborator(
        VclCompilation.class,
        "compilation"
    );
    private final RuleDeployment active = new RuleDeployment(
        id(10),
        id(11),
        id(12),
        id(13),
        id(14),
        BUNDLE,
        id(15),
        RuleDeploymentState.ACTIVE,
        1
    );

    static Set<String> scenarios() throws IOException {
        return CallTranscript.recorded(TRANSCRIPTS).keySet();
    }

    @ParameterizedTest
    @MethodSource("scenarios")
    void keepsCallOrderAndStoredBytes(String scenario) throws IOException {
        assertEquals(
            CallTranscript.recorded(TRANSCRIPTS).get(scenario),
            finish(Scenario.of(scenario))
        );
    }

    private String finish(Scenario scenario) {
        var key = key(scenario);
        var recipe = new IntervalWindowSchedule.Recipe(
            NODE,
            PLAN,
            GENERATION,
            WINDOW,
            DUE,
            scenario.subject() ? SUBJECT : null,
            scenario.prefix(),
            scenario.predecessor().early() ? EARLIER : null,
            7,
            scenario.predecessor().terminal() ? EARLIER : null
        );
        String pins = IntervalWindowSchedule.pins(key, active, recipe);
        var scheduled = new KeyedStateStore.ScheduledTimer(
            IntervalWindowSchedule.timer(pins, recipe),
            3
        );
        transcript.name(key, "key");
        transcript.name(pins, "pins");
        transcript.name(active, "deployment");
        transcript.name(WINDOW, "window");
        transcript.name(coverage(WINDOW.endExclusive()), "proof");
        var owner = owner(scenario);
        var timing = transcript.collaborator(VclTimingPlan.class, "timing");
        doReturn(scenario.proof() != Proof.SOURCE_BUSY)
            .when(timing)
            .idleExpired(any(), any());
        stubEvaluators(scenario);
        stubStore(scenario, key, pins, recipe, scheduled);
        try (var timings = mockStatic(VclTimingPlan.class)) {
            timings.when(() -> VclTimingPlan.compile(compilation)).thenReturn(timing);
            return transcript.of(() ->
                new WorkerIntervalFinalization(owner).finishIntervalWindow(
                    active,
                    store,
                    new KeyedStateStore.DueTimer(key, pins, scheduled),
                    compiler,
                    HOLDER
                )
            );
        }
    }

    private KeyedStateStore.Key key(Scenario scenario) {
        String subject = scenario.operator().aggregate()
            ? AGGREGATE_SUBJECT
            : VclWindowSessionKernel.identity(ScalarValue.known(new VclParser(), SUBJECT));
        return new KeyedStateStore.Key(
            active.account(),
            active.rule(),
            active.epoch(),
            scenario.fault() == Fault.SUBJECT ? "d".repeat(64) : subject,
            IntervalWindowSchedule.occurrence(WINDOW)
        );
    }

    private WorkerRuleCompilationSnapshots owner(Scenario scenario) {
        var input = mock(ReviewedInput.class);
        boolean aggregate = scenario.operator().aggregate();
        var nodes = new ReviewedRuleNodes(
            id(16),
            aggregate ? NODE : null,
            null,
            false,
            null,
            null,
            aggregate ? null : NODE
        );
        doReturn(nodes).when(input).nodes();
        doReturn(scenario.operator().referenced()).when(input).references();
        doReturn(journal).when(input).start();
        doReturn(snapshot).when(input).snapshot(journal);
        doReturn(new SourceBindingSnapshots.Target(id(20), 2))
            .when(input)
            .target();
        doReturn(GENERATION).when(journal).inputGeneration();
        doReturn("9").when(journal).capturedHeadCheckpoint();
        doReturn(journal).when(journal).atCurrentHead();
        doReturn(START).when(journal).lastRecordedAt();
        var owner = spy(
            new WorkerRuleCompilationSnapshots(deployments, captures, null, null, null, checkpoints)
        );
        doReturn(active).when(owner).current(active);
        doReturn(input).when(owner).reviewedInput(active);
        var restored = new RuleCompilationSnapshots.PreparedStart(null, lookups, compilation);
        doReturn(restored).when(checkpoints).restoreWindowReferences(any(), any());
        doReturn(restored).when(checkpoints).restoreWindowReferences(any(), any(), any());
        return owner;
    }

    private void stubEvaluators(Scenario scenario) {
        String plan = scenario.fault() == Fault.PLAN ? "e".repeat(64) : PLAN;
        var union = mock(VclIntervalUnionPlan.class);
        doReturn(plan).when(union).digest();
        doReturn(union).when(compiled.intervals()).prepareIntervalUnion(any(), any());
        doReturn(batch)
            .when(compiled.windows())
            .prepareJournalWindowBatch(any(), anyString(), anyLong(), anyBoolean());
        doReturn(compilation).when(snapshot).compile(any());
        doReturn(decision).when(compiled.intervals()).intervalDecision(any(), any(), any());
        doReturn(
            scenario.fault() == Fault.INTENT
                ? Optional.empty()
                : Optional.of(
                      new DurableJournalWindow.AlertIntent(
                          BUNDLE,
                          active.grant(),
                          4,
                          "f".repeat(64),
                          id(16),
                          "1".repeat(64),
                          "WARNING"
                      )
                  )
        )
            .when(compiled.sessions())
            .sessionAlertIntent(any(), any());
        doReturn(plan).when(batch).evaluatorPlanDigest();
        doReturn(AGGREGATE_SUBJECT).when(batch).aggregateSubjectDigest(any());
        doReturn(true).when(batch).usesCountPrefixes();
        doReturn(plan).when(lookups).intervalPlanDigest(any());
        doReturn(batch).when(lookups).journalAggregate(any());
        doReturn(compilation).when(lookups).compilation();
        doReturn(decision).when(lookups).intervalDecision(any(), any());
        doReturn(Map.<String, RuleStartCheckpoint.ReferencePin>of())
            .when(lookups)
            .referenceStartPins();
        doReturn(verdict(scenario)).when(decision).evaluate(any());
        doReturn(verdict(scenario)).when(decision).evaluateLowerBound(any());
        doAnswer(call -> union(call, scenario, 4, 6))
            .when(compiled.intervals())
            .proveDirectIntervalPrefix(any(), any(), any(), any(), any(), anyLong(), any());
        doAnswer(call -> union(call, scenario, -1, 5))
            .when(compiled.intervals())
            .finalizeDirectIntervalUnion(any(), any(), any(), any(), anyLong(), any());
        doAnswer(call -> union(call, scenario, 3, 6))
            .when(lookups)
            .proveIntervalPrefix(any(), any(), any(), any(), any(), anyLong(), any());
        doAnswer(call -> union(call, scenario, -1, 5))
            .when(lookups)
            .finalizeIntervalUnion(any(), any(), any(), any(), anyLong(), any());
        doAnswer(call -> {
            Instant through = call.getArgument(2);
            if (!proven(call, scenario, through, 4)) {
                return Optional.empty();
            }
            return Optional.of(
                new RuleJournalWindowBatch.CoveredAggregate(
                    through,
                    new RuleStartCheckpoint.JournalCut("8", "2".repeat(64)),
                    "3".repeat(64),
                    coverage(through),
                    value(scenario),
                    verdict(scenario)
                )
            );
        })
            .when(batch)
            .evaluateCovered(any(), any(), any(), anyLong(), any());
        doReturn(
            new JdbcJournalWatermarks.Candidate(
                "4".repeat(64),
                START,
                DUE,
                WINDOW.endExclusive(),
                "5".repeat(64),
                WINDOW
            )
        )
            .when(batch)
            .coveredFrontier(any(), any(), any(), any(), any());
    }

    private Optional<RuleIntervalPreparation.IntervalFinalization> union(
        InvocationOnMock call,
        Scenario scenario,
        int throughArgument,
        int proofArgument
    ) {
        Instant through =
            throughArgument < 0 ? WINDOW.endExclusive() : call.getArgument(throughArgument);
        if (!proven(call, scenario, through, proofArgument)) {
            return Optional.empty();
        }
        return Optional.of(
            new RuleIntervalPreparation.IntervalFinalization(
                new RuleCompilationSnapshot.WindowPreview("3".repeat(64), value(scenario)),
                coverage(through),
                "2".repeat(64),
                "8",
                through
            )
        );
    }

    /** Asks for the proof like the real evaluator, so that a wrong due time is refused. */
    private static boolean proven(
        InvocationOnMock call,
        Scenario scenario,
        Instant through,
        int proofArgument
    ) {
        BiFunction<Instant, Instant, UUID> discover = call.getArgument(proofArgument);
        discover.apply(START, through.plus(ALLOWED_LATENESS));
        return through.equals(WINDOW.endExclusive())
            ? scenario.proof() == Proof.CLOSE
            : scenario.proof() == Proof.PREFIX;
    }

    private void stubStore(
        Scenario scenario,
        KeyedStateStore.Key key,
        String pins,
        IntervalWindowSchedule.Recipe recipe,
        KeyedStateStore.ScheduledTimer scheduled
    ) {
        doReturn(
            new KeyedStateStore.OutputStatus(
                new KeyedStateStore.Output(
                    EARLIER,
                    KeyedStateStore.OutputKind.MEASURE,
                    null,
                    KeyedStateStore.State.parse(earlier(scenario.predecessor()).toString())
                ),
                2,
                null,
                null
            )
        )
            .when(store)
            .inspectOutput(any(), any(), any());
        doReturn(scenario.proof() == Proof.TOO_EARLY ? START : DUE)
            .when(store)
            .databaseTime();
        var lease = new KeyedStateStore.Lease(
            HOLDER,
            1,
            key.digest(),
            pins,
            DUE.plus(Duration.ofMinutes(5)),
            new KeyedStateStore.Snapshot(3, recipe.state()),
            scenario.fault() == Fault.TIMER ? List.of() : List.of(scheduled)
        );
        transcript.name(lease, "lease");
        doReturn(lease).when(store).acquire(any(), any(), any());
        doAnswer(call -> {
            Instant until = call.getArgument(2);
            var accepted = until.minus(ALLOWED_LATENESS);
            return scenario.fault() == Fault.COVERAGE
                ? coverage(accepted.minusSeconds(1))
                : coverage(accepted);
        })
            .when(journal)
            .coverage(any(), any(), any(), anyBoolean());
    }

    private static JsonNode earlier(Predecessor predecessor) {
        boolean matched =
            predecessor != Predecessor.EARLY_WITHOUT_MATCH &&
            predecessor != Predecessor.FINAL_WITHOUT_MATCH &&
            predecessor != Predecessor.FINAL_WITH_BASIS;
        var measure = JsonNodeFactory.instance
            .objectNode()
            .put("profile", "vcl-interval-final-measure-1")
            .put("node", NODE)
            .put("finalized", predecessor.terminal())
            .put("windowStart", WINDOW.startInclusive().toString())
            .put(
                "windowEnd",
                predecessor == Predecessor.FINAL_OF_OTHER_WINDOW
                    ? DUE.toString()
                    : WINDOW.endExclusive().toString()
            );
        if (predecessor == Predecessor.FINAL_WITH_BASIS) {
            measure.put("alertBasis", BASIS.toString());
        }
        if (predecessor == Predecessor.FINAL_WITH_REFERENCES) {
            measure
                .putObject("referenceOverride")
                .putObject("lookup")
                .put("canonicalQuery", "{}")
                .put("manifestDigest", "6".repeat(64))
                .put("intervalField", id(21).toString());
        }
        var decision = measure.putObject("decision").put("status", "OK");
        decision.putObject("literal").put("type", "BOOLEAN").put("value", matched);
        return measure;
    }

    private static ScalarValue value(Scenario scenario) {
        return scenario.verdict() == Verdict.UNKNOWN
            ? ScalarValue.unknown("AGGREGATE_INPUT_UNKNOWN", List.of(id(30), id(31)))
            : ScalarValue.known(new VclParser(), "{\"type\":\"TEXT\",\"value\":\"measured\"}");
    }

    private static JsonNode verdict(Scenario scenario) {
        var verdict = JsonNodeFactory.instance
            .objectNode()
            .put("nodeId", "decision")
            .put("status", scenario.verdict() == Verdict.UNKNOWN ? "UNKNOWN" : "OK");
        if (scenario.verdict() != Verdict.UNKNOWN) {
            verdict
                .putObject("literal")
                .put("type", "BOOLEAN")
                .put("value", scenario.verdict() == Verdict.MATCH);
        }
        return verdict;
    }

    private static VclSourceCoverage coverage(Instant through) {
        return new VclSourceCoverage(
            id(40),
            GENERATION,
            id(41),
            VclSourceCoverageStatus.COVERED,
            null,
            "8",
            new VclSourceCoverage.Evidence(
                id(40),
                GENERATION,
                new VclSourceCoverage.Position(id(42), "5"),
                START,
                through.plus(ALLOWED_LATENESS),
                VclSourceEventTimeBasis.SOURCE_EVENT_TIME_V1,
                List.of()
            ),
            DUE
        );
    }

    private static UUID id(long value) {
        return new UUID(0, value);
    }
}

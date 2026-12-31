package com.voltcanary.analytics.vcl.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.analytics.vcl.DurableWindowSession;
import com.voltcanary.analytics.vcl.DurableZoneSession;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.RuleDeploymentState;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.analytics.vcl.SpatialFeatureSnapshot;
import com.voltcanary.analytics.vcl.VclDurationWitnessKernel;
import com.voltcanary.analytics.vcl.VclSessionAbsenceKernel;
import com.voltcanary.analytics.vcl.VclTimingPlan;
import com.voltcanary.analytics.vcl.VclWindowPlan;
import com.voltcanary.analytics.vcl.VclWindowSessionKernel;
import com.voltcanary.analytics.vcl.VclZoneSessionKernel;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclParser;
import com.voltcanary.vcl.VclSourceCoverage;
import com.voltcanary.vcl.VclSourceCoverageStatus;
import com.voltcanary.vcl.VclSourceEventTimeBasis;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Pins the order of owner calls and the stored bytes when a closed session is finished. */
class WorkerSessionFinalizationTest {

    private static final String TRANSCRIPTS = "/vcl/session-finalization.txt";
    private static final String NODE = "node";
    private static final String BUNDLE = "b".repeat(64);
    private static final String PINS = "a".repeat(64);
    private static final long TRIGGER = 7;
    private static final Instant BOUNDARY = Instant.parse("2026-01-01T00:00:00Z");
    private static final Duration ALLOWED_LATENESS = Duration.ofMinutes(1);
    private static final VclWindowPlan.Window WINDOW = window(60, 70);
    private static final Instant DUE = WINDOW.endExclusive().plus(ALLOWED_LATENESS);
    private static final UUID GENERATION = id(1);
    private static final UUID EARLIER = id(2);
    private static final UUID BASIS = id(3);
    private static final UUID HOLDER = id(4);
    private static final UUID ZONE = id(5);
    private static final KeyedStateStore.State SAVED = KeyedStateStore.State.parse(
        "{\"phase\":\"CLOSED\"}"
    );

    /** What the evaluator answers, in the order of its calls. */
    enum Replay {
        CLOSED,
        REOPENED,
        REOPENED_THEN_CLOSED,
        WIDER_ONCE,
        WIDER_TWICE,
        ALWAYS_WIDER,
        WITHOUT_WINDOW,
        COVERAGE_UNKNOWN,
    }

    enum Proof {
        COVERED,
        UNQUALIFIED,
        MISSING,
        STALE,
    }

    enum Previous {
        NONE,
        WITH_BASIS,
        WITHOUT_BASIS,
        OF_OTHER_NODE,
    }

    enum Verdict {
        MATCH,
        NO_MATCH,
        NO_MATCH_WITHOUT_WITNESS,
        UNKNOWN,
    }

    enum Fault {
        NONE,
        IDLE_SOURCE,
        TIMER,
        COVERAGE,
        INTENT,
        STATE,
    }

    record Scenario(
        boolean zone,
        Replay replay,
        Proof proof,
        Previous previous,
        Verdict verdict,
        Fault fault
    ) {
        static Scenario of(String name) {
            var parts = name.split("/");
            return new Scenario(
                parts[0].equals("ZONE"),
                Replay.valueOf(parts[1]),
                Proof.valueOf(parts[2]),
                Previous.valueOf(parts[3]),
                Verdict.valueOf(parts[4]),
                Fault.valueOf(parts[5])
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
    private final WorkerSourceCaptureSnapshots captures = transcript.collaborator(
        WorkerSourceCaptureSnapshots.class,
        "captures"
    );
    private final WorkerCircleReads circles = transcript.collaborator(
        WorkerCircleReads.class,
        "circles"
    );
    private final VclSessionAbsenceKernel.Plan plan = transcript.collaborator(
        VclSessionAbsenceKernel.Plan.class,
        "plan"
    );
    private final VclTimingPlan timing = transcript.collaborator(VclTimingPlan.class, "timing");
    private final VclCompiler compiler = transcript.collaborator(VclCompiler.class, "compiler");
    private final RuleDeployment active = new RuleDeployment(
        id(10),
        id(11),
        id(12),
        id(13),
        id(14),
        BUNDLE,
        id(15),
        RuleDeploymentState.ACTIVE,
        1,
        null,
        new RuleDeployment.CutoverStart(null, BOUNDARY, "c".repeat(64)),
        BOUNDARY.plus(Duration.ofMinutes(5))
    );
    private final KeyedStateStore.Key key = new KeyedStateStore.Key(
        active.account(),
        active.rule(),
        active.epoch(),
        "d".repeat(64),
        "e".repeat(64)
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
        transcript.name(key, "key");
        transcript.name(PINS, "pins");
        transcript.name(active, "deployment");
        transcript.name(WINDOW, "window");
        var scheduled = scheduled(scenario);
        var owner = owner(scenario);
        stubPlan(scenario);
        stubStore(scenario, scheduled);
        var windowState = mock(VclWindowSessionKernel.State.class);
        doReturn(
            scenario.fault() == Fault.STATE
                ? VclWindowSessionKernel.Phase.OPEN
                : VclWindowSessionKernel.Phase.CLOSED
        )
            .when(windowState)
            .phase();
        doReturn(WINDOW.startInclusive()).when(windowState).firstAt();
        doReturn(WINDOW.endExclusive()).when(windowState).lastAt();
        var zoneState = mock(VclZoneSessionKernel.State.class);
        doReturn(
            scenario.fault() == Fault.STATE
                ? VclZoneSessionKernel.Phase.OPEN
                : VclZoneSessionKernel.Phase.CLOSED
        )
            .when(zoneState)
            .phase();
        doReturn(WINDOW.startInclusive()).when(zoneState).enteredAt();
        doReturn(WINDOW.endExclusive()).when(zoneState).lastAt();
        var geometry = new DurableZoneSession.GeometryPin(ZONE, 6);
        try (
            var windows = mockStatic(DurableWindowSession.class);
            var zones = mockStatic(DurableZoneSession.class);
            var kernels = mockConstruction(VclSessionAbsenceKernel.class, (kernel, context) -> {
                var answers = answers(scenario);
                doAnswer(call -> next(answers))
                    .when(kernel)
                    .evaluate(any(), any(VclWindowSessionKernel.State.class), any(), any(), any());
                doAnswer(call -> next(answers))
                    .when(kernel)
                    .evaluate(any(), any(VclZoneSessionKernel.State.class), any(), any(), any());
            })
        ) {
            windows.when(() -> DurableWindowSession.decode(key, SAVED)).thenReturn(windowState);
            zones.when(() -> DurableZoneSession.sessionState(key, SAVED)).thenReturn(zoneState);
            zones.when(() -> DurableZoneSession.geometryPin(key, SAVED)).thenReturn(geometry);
            return transcript.of(() ->
                new WorkerSessionFinalization(owner).finishSessionAbsence(
                    active,
                    store,
                    new KeyedStateStore.DueTimer(key, PINS, scheduled),
                    compiler,
                    HOLDER
                )
            );
        }
    }

    private static KeyedStateStore.ScheduledTimer scheduled(Scenario scenario) {
        boolean correction = scenario.previous() != Previous.NONE;
        var wait = JsonNodeFactory.instance
            .objectNode()
            .put("profile", "vcl-session-absence-wait-1")
            .put("node", NODE)
            .put("checkpoint", "5")
            .put("openedAt", WINDOW.startInclusive().toString())
            .put("trigger", Long.toString(TRIGGER))
            .put("previous", correction ? EARLIER.toString() : null)
            .put("through", correction ? WINDOW.endExclusive().plusSeconds(30).toString() : null)
            .put("stateDigest", SAVED.digest());
        return new KeyedStateStore.ScheduledTimer(
            new KeyedStateStore.Timer(
                SessionAbsenceSchedule.id(PINS, "wait"),
                KeyedStateStore.TimerKind.WAIT_TIMEOUT,
                DUE,
                KeyedStateStore.State.parse(wait.toString())
            ),
            3
        );
    }

    private WorkerRuleCompilationSnapshots owner(Scenario scenario) {
        var policy = mock(EvidencePolicySnapshot.class);
        doReturn(3).when(policy).observationReferenceLimit();
        var input = mock(ReviewedInput.class);
        var nodes = new ReviewedRuleNodes(
            id(16),
            null,
            "session",
            scenario.zone(),
            NODE,
            null,
            null
        );
        doReturn(nodes).when(input).nodes();
        doReturn(policy).when(input).policy();
        doReturn(journal).when(input).start();
        doReturn(snapshot).when(input).snapshot(journal);
        doReturn(new SourceBindingSnapshots.Target(id(20), 2))
            .when(input)
            .target();
        doReturn(GENERATION).when(journal).inputGeneration();
        doReturn("9").when(journal).capturedHeadCheckpoint();
        doReturn(journal).when(journal).atCurrentHead();
        doReturn(BOUNDARY).when(journal).lastRecordedAt();
        doAnswer(call ->
            coverage(
                scenario.fault() == Fault.COVERAGE ? Proof.UNQUALIFIED : Proof.COVERED,
                call.getArgument(1),
                call.getArgument(2)
            )
        )
            .when(journal)
            .coverage(any(), any(), any(), anyBoolean());
        doReturn(scenario.proof() == Proof.MISSING ? null : id(40))
            .when(captures)
            .findCoverage(any(), any(), any(), anyLong(), any(), any(), any(), anyLong());
        var owner = spy(
            new WorkerRuleCompilationSnapshots(null, captures, null, null, circles, null)
        );
        doReturn(active).when(owner).current(active);
        doReturn(input).when(owner).reviewedInput(active);
        return owner;
    }

    private void stubPlan(Scenario scenario) {
        var geometry = transcript.collaborator(SpatialFeatureSnapshot.class, "geometry");
        doReturn(geometry).when(circles).read(any(), any(), anyLong(), any());
        doReturn("scope").when(snapshot).sessionScope();
        doReturn(plan)
            .when(compiled.sessions())
            .prepareSessionAbsence(any(), any(), any(), any(), any());
        doReturn("scope").when(plan).scope();
        doReturn(timing).when(plan).timing();
        doReturn(BOUNDARY.plus(Duration.ofMinutes(20)))
            .when(plan)
            .replayStart(any(), any());
        doReturn(WINDOW.endExclusive().plus(Duration.ofMinutes(20)))
            .when(plan)
            .replayEnd(any());
        doAnswer(call -> ((Instant) call.getArgument(0)).plus(ALLOWED_LATENESS))
            .when(timing)
            .windowCloseDueAt(any());
        doReturn(scenario.fault() == Fault.IDLE_SOURCE)
            .when(timing)
            .idleExpired(any(), any());
        doAnswer(call -> {
            VclWindowPlan.Window covered = call.getArgument(4);
            UUID proof = call.getArgument(6);
            return new RuleSessionPreparation.SessionAbsenceInput(
                new VclSessionAbsenceKernel.InputCut(
                    id(20),
                    2,
                    id(41),
                    GENERATION,
                    scenario.proof() == Proof.STALE ? "6" : "9",
                    List.of(),
                    null,
                    scenario.previous() == Previous.WITH_BASIS ? id(43) : null,
                    null
                ),
                proof == null
                    ? null
                    : coverage(
                          scenario.proof(),
                          covered.startInclusive(),
                          covered.endExclusive().plus(ALLOWED_LATENESS)
                      ),
                8
            );
        })
            .when(compiled.sessions())
            .readSessionAbsenceInput(any(), any(), any(), any(), any(), any(), any(), anyBoolean());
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
    }

    private void stubStore(Scenario scenario, KeyedStateStore.ScheduledTimer scheduled) {
        var saved = new KeyedStateStore.Snapshot(3, SAVED);
        doReturn(saved).when(store).inspect(any(), any());
        doReturn(DUE).when(store).databaseTime();
        var measure = JsonNodeFactory.instance
            .objectNode()
            .put("profile", SessionAbsenceSchedule.MEASURE)
            .put("node", scenario.previous() == Previous.OF_OTHER_NODE ? "other" : NODE)
            .put(
                "alertBasis",
                scenario.previous() == Previous.WITH_BASIS ? BASIS.toString() : null
            );
        doReturn(
            new KeyedStateStore.OutputStatus(
                new KeyedStateStore.Output(
                    EARLIER,
                    KeyedStateStore.OutputKind.MEASURE,
                    null,
                    KeyedStateStore.State.parse(measure.toString())
                ),
                2,
                null,
                null
            )
        )
            .when(store)
            .inspectOutput(any(), any(), any());
        var lease = new KeyedStateStore.Lease(
            HOLDER,
            1,
            key.digest(),
            PINS,
            DUE.plus(Duration.ofMinutes(5)),
            saved,
            scenario.fault() == Fault.TIMER ? List.of() : List.of(scheduled)
        );
        transcript.name(lease, "lease");
        doReturn(lease).when(store).acquire(any(), any(), any());
    }

    private static VclSessionAbsenceKernel.Result next(
        Deque<VclSessionAbsenceKernel.Result> answers
    ) {
        return answers.size() == 1 ? answers.getFirst() : answers.removeFirst();
    }

    private static Deque<VclSessionAbsenceKernel.Result> answers(Scenario scenario) {
        var open = result(ScalarValue.unknown("SESSION_REPLAY_OPEN", List.of()), null, null);
        var closed = decided(scenario.verdict(), WINDOW);
        return new ArrayDeque<>(
            switch (scenario.replay()) {
                case CLOSED -> List.of(closed);
                case REOPENED -> List.of(open);
                case REOPENED_THEN_CLOSED -> List.of(open, closed);
                case WIDER_ONCE -> List.of(decided(scenario.verdict(), window(58, 75)));
                case WIDER_TWICE -> List.of(
                    decided(scenario.verdict(), window(60, 75)),
                    decided(scenario.verdict(), window(50, 72))
                );
                case ALWAYS_WIDER -> List.of(
                    decided(scenario.verdict(), window(59, 71)),
                    decided(scenario.verdict(), window(58, 72)),
                    decided(scenario.verdict(), window(57, 73)),
                    decided(scenario.verdict(), window(56, 74))
                );
                case WITHOUT_WINDOW -> List.of(
                    result(
                        ScalarValue.unknown("SESSION_INPUT_UNKNOWN", List.of(id(33))),
                        null,
                        null
                    )
                );
                case COVERAGE_UNKNOWN -> List.of(
                    result(
                        ScalarValue.unknown("SESSION_COVERAGE_UNKNOWN", List.of(id(34))),
                        null,
                        WINDOW
                    )
                );
            }
        );
    }

    private static VclSessionAbsenceKernel.Result decided(
        Verdict verdict,
        VclWindowPlan.Window window
    ) {
        var absence =
            verdict == Verdict.UNKNOWN
                ? ScalarValue.unknown("SESSION_INPUT_UNKNOWN", List.of(id(30), id(31)))
                : ScalarValue.known(
                      new VclParser(),
                      "{\"type\":\"BOOLEAN\",\"value\":" + (verdict == Verdict.MATCH) + "}"
                  );
        boolean witnessed = verdict != Verdict.NO_MATCH_WITHOUT_WITNESS;
        return result(
            absence,
            new VclDurationWitnessKernel.Result(
                absence,
                12,
                witnessed ? id(35) : null,
                witnessed ? id(36) : null,
                List.of()
            ),
            window
        );
    }

    private static VclSessionAbsenceKernel.Result result(
        ScalarValue absence,
        VclDurationWitnessKernel.Result witness,
        VclWindowPlan.Window window
    ) {
        return new VclSessionAbsenceKernel.Result(
            witness,
            absence,
            window,
            window == null ? null : id(37),
            window == null ? null : id(38),
            witness == null ? List.of() : List.of(id(39))
        );
    }

    private static VclSourceCoverage coverage(Proof proof, Instant from, Instant until) {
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
                from,
                until,
                proof == Proof.UNQUALIFIED ? null : VclSourceEventTimeBasis.SOURCE_EVENT_TIME_V1,
                List.of()
            ),
            until.plusSeconds(1)
        );
    }

    private static VclWindowPlan.Window window(int fromMinute, int untilMinute) {
        return new VclWindowPlan.Window(
            BOUNDARY.plus(Duration.ofMinutes(fromMinute)),
            BOUNDARY.plus(Duration.ofMinutes(untilMinute))
        );
    }

    private static UUID id(long value) {
        return new UUID(0, value);
    }
}

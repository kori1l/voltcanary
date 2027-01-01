package com.voltcanary.analytics.vcl.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.analytics.vcl.DurableWindowSession;
import com.voltcanary.analytics.vcl.DurableZoneSession;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.RuleDeploymentState;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.analytics.vcl.SpatialFeatureSnapshot;
import com.voltcanary.analytics.vcl.VclSustainedPlan;
import com.voltcanary.analytics.vcl.VclTimingPlan;
import com.voltcanary.analytics.vcl.VclWindowPlan;
import com.voltcanary.analytics.vcl.VclWindowSessionKernel;
import com.voltcanary.analytics.vcl.VclZoneSessionKernel;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclCompilation;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclObservationPage;
import com.voltcanary.vcl.VclParser;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.MockedStatic;

/** Pins which operator receives a journal row, and the order of the calls around it. */
class WorkerObservationOpeningTest {

    private static final String TRANSCRIPTS = "/vcl/observation-opening.txt";
    private static final String NODE = "node";
    private static final String ABSENCE = "absence";
    private static final String BUNDLE = "b".repeat(64);
    private static final String PINS = "a".repeat(64);
    private static final Instant BOUNDARY = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant OBSERVED = BOUNDARY.plus(Duration.ofMinutes(30));
    private static final UUID GENERATION = id(1);
    private static final UUID HOLDER = id(4);
    private static final UUID ZONE = id(5);
    private static final KeyedStateStore.State SAVED = KeyedStateStore.State.parse(
        "{\"phase\":\"CLOSED\"}"
    );

    enum Operator {
        ZONE,
        WINDOW,
        INTERVAL,
        REFERENCED_INTERVAL,
        SUSTAINED,
        AGGREGATE,
        REFERENCED_AGGREGATE;

        boolean session() {
            return this == ZONE || this == WINDOW;
        }

        boolean referenced() {
            return this == REFERENCED_AGGREGATE || this == REFERENCED_INTERVAL;
        }
    }

    enum Row {
        ROUTED,
        EXCLUDED,
        WITHOUT_ROUTE,
        BEFORE_BOUNDARY,
        FROM_FUTURE,
    }

    enum Saved {
        NOTHING,
        COMMITTED,
        DRAINING_PREDECESSOR,
    }

    enum Head {
        AHEAD,
        REACHED,
        REGRESSED,
        ADVANCED_BY_OTHER,
    }

    /** How a session reacts to a row that names no session. */
    enum Candidate {
        RESCHEDULED,
        ALREADY_SCHEDULED,
        SEEN,
        CONFLICT,
        ELSEWHERE,
        CHANGED,
    }

    record Scenario(
        Operator operator,
        boolean draining,
        Row row,
        Saved saved,
        Head head,
        Candidate candidate
    ) {
        static Scenario of(String name) {
            var parts = name.split("/");
            return new Scenario(
                Operator.valueOf(parts[0]),
                parts[1].equals("DRAINING"),
                Row.valueOf(parts[2]),
                Saved.valueOf(parts[3]),
                Head.valueOf(parts[4]),
                Candidate.valueOf(parts[5])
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
    private final RulePreparedLookups lookups = transcript.collaborator(
        RulePreparedLookups.class,
        "lookups"
    );
    private final RuleJournalWindowBatch batch = transcript.collaborator(
        RuleJournalWindowBatch.class,
        "batch"
    );
    private final RuleZoneBatch zones = transcript.collaborator(RuleZoneBatch.class, "zones");
    private final RuleSessionBatch windows = transcript.collaborator(
        RuleSessionBatch.class,
        "windows"
    );
    private final WorkerStartCheckpoints checkpoints = transcript.collaborator(
        WorkerStartCheckpoints.class,
        "checkpoints"
    );
    private final VclTimingPlan timing = transcript.collaborator(VclTimingPlan.class, "timing");
    private final VclCompilation compilation = transcript.collaborator(
        VclCompilation.class,
        "compilation"
    );
    private final VclCompiler compiler = transcript.collaborator(VclCompiler.class, "compiler");
    private final KeyedStateStore.Key key = new KeyedStateStore.Key(
        id(11),
        id(12),
        id(13),
        "d".repeat(64),
        "e".repeat(64)
    );

    static Set<String> scenarios() throws IOException {
        return CallTranscript.recorded(TRANSCRIPTS).keySet();
    }

    @ParameterizedTest
    @MethodSource("scenarios")
    void keepsRoutesAndCallOrder(String scenario) throws IOException {
        assertEquals(
            CallTranscript.recorded(TRANSCRIPTS).get(scenario),
            open(Scenario.of(scenario))
        );
    }

    private String open(Scenario scenario) {
        var active = new RuleDeployment(
            id(10),
            key.accountId(),
            key.ruleId(),
            key.deploymentEpoch(),
            id(14),
            BUNDLE,
            id(15),
            scenario.draining() ? RuleDeploymentState.DRAINING : RuleDeploymentState.ACTIVE,
            1,
            null,
            new RuleDeployment.CutoverStart(null, BOUNDARY, "c".repeat(64)),
            null
        );
        transcript.name(key, "key");
        transcript.name(PINS, "pins");
        transcript.name(active, "deployment");
        transcript.name(event(scenario, 6), "row6");
        transcript.name(event(scenario, 7), "row7");
        var owner = owner(scenario, active);
        stubJournal(scenario);
        stubStore(scenario);
        stubSessions(scenario);
        stubWindows(scenario);
        try (
            var timings = mockStatic(VclTimingPlan.class);
            var compilations = mockStatic(IntervalWindowStaging.class);
            var schedules = mockStatic(IntervalWindowSchedule.class, CALLS_REAL_METHODS);
            var waits = mockStatic(SessionAbsenceSchedule.class)
        ) {
            timings.when(() -> VclTimingPlan.compile(compilation)).thenReturn(timing);
            compilations
                .when(() ->
                    IntervalWindowStaging.correctionRange(any(), any(), any(), anyBoolean())
                )
                .thenAnswer(call -> {
                    transcript.note("correctionRange", call.getArguments());
                    return new VclWindowPlan.Window(OBSERVED, OBSERVED.plusSeconds(1));
                });
            schedules
                .when(() ->
                    IntervalWindowSchedule.stageCorrected(any(), any(), any(), anyLong(), any())
                )
                .thenAnswer(call -> {
                    transcript.note("stageCorrected", call.getArguments());
                    return null;
                });
            stubWaits(waits, scenario);
            return transcript.of(() -> {
                owner.openPage(active, store, compiler, HOLDER);
            });
        }
    }

    private WorkerRuleCompilationSnapshots owner(Scenario scenario, RuleDeployment active) {
        var operator = scenario.operator();
        boolean interval =
            operator == Operator.INTERVAL || operator == Operator.REFERENCED_INTERVAL;
        boolean aggregate =
            operator == Operator.AGGREGATE || operator == Operator.REFERENCED_AGGREGATE;
        var nodes = new ReviewedRuleNodes(
            id(16),
            aggregate ? NODE : null,
            operator.session() ? NODE : null,
            operator == Operator.ZONE,
            operator.session() ? ABSENCE : null,
            operator == Operator.SUSTAINED ? NODE : null,
            interval ? NODE : null
        );
        var input = mock(ReviewedInput.class);
        doReturn(nodes).when(input).nodes();
        doReturn(operator.referenced()).when(input).references();
        doReturn(journal).when(input).start();
        doReturn(snapshot).when(input).snapshot(journal);
        doReturn(new SourceBindingSnapshots.Target(id(20), 2))
            .when(input)
            .target();
        var owner = spy(
            new WorkerRuleCompilationSnapshots(
                null,
                null,
                null,
                null,
                transcript.collaborator(WorkerCircleReads.class, "circles"),
                checkpoints
            )
        );
        doAnswer(call -> {
            transcript.note("current", call.getArguments());
            return active;
        })
            .when(owner)
            .current(active);
        doReturn(input).when(owner).reviewedInput(active);
        doReturn(new RuleCompilationSnapshots.PreparedStart(null, lookups, compilation))
            .when(checkpoints)
            .restoreWindowReferences(any(), any());
        return owner;
    }

    private void stubJournal(Scenario scenario) {
        doReturn(journal).when(journal).atCurrentHead();
        doReturn(GENERATION).when(journal).inputGeneration();
        doReturn("2").when(journal).generationStartCheckpoint();
        doReturn(
            switch (scenario.head()) {
                case AHEAD, ADVANCED_BY_OTHER -> "9";
                case REACHED -> "5";
                case REGRESSED -> "4";
            }
        )
            .when(journal)
            .capturedHeadCheckpoint();
        var page = mock(VclObservationPage.class);
        doReturn(List.of(event(scenario, 6), event(scenario, 7)))
            .when(page)
            .observations();
        doReturn(page).when(journal).readPage(any(), anyInt());
        doReturn(
            scenario.row() == Row.FROM_FUTURE
                ? VclTimingPlan.Admission.QUARANTINED_FUTURE
                : VclTimingPlan.Admission.ELIGIBLE_TIME
        )
            .when(timing)
            .classify(any(), any());
    }

    private void stubStore(Scenario scenario) {
        doReturn(5L).when(store).openingCheckpoint(any(), any(), anyLong());
        doReturn(3L).when(store).referenceCorrectionRevision(any());
        doReturn(scenario.head() != Head.ADVANCED_BY_OTHER)
            .when(store)
            .advanceOpeningCheckpoint(any(), any(), anyLong(), anyLong(), anyLong(), any());
        boolean committed = scenario.saved() == Saved.COMMITTED;
        doReturn(
            committed ? Optional.of(new DurableZoneSession.GeometryPin(id(6), 8)) : Optional.empty()
        )
            .when(store)
            .zonePin(any());
        doReturn(committed).when(store).hasCommittedState(any());
        doReturn(scenario.saved() == Saved.DRAINING_PREDECESSOR)
            .when(store)
            .drainingOccurrence(any(RuleDeployment.class), any());
        var corrected = List.of(new JdbcKeyedStateStore.CorrectedWindow(key, PINS));
        doReturn(corrected).when(store).registeredWindows(any(), any());
        doReturn(corrected).when(store).correctedWindows(any(), any(), any());
        stubCandidate(scenario);
    }

    private void stubCandidate(Scenario scenario) {
        doReturn(List.of(new JdbcKeyedStateStore.SessionCandidate(key, PINS, BOUNDARY)))
            .when(store)
            .sessionCandidates(any(), any());
        var saved = new KeyedStateStore.Snapshot(3, SAVED);
        doReturn(saved).when(store).inspect(any(), any());
        doAnswer(call -> {
            if (
                scenario.candidate() != Candidate.SEEN && scenario.candidate() != Candidate.CONFLICT
            ) {
                return Optional.empty();
            }
            var receipt = mock(KeyedStateStore.InputReceipt.class);
            UUID input = call.getArgument(3);
            var event = event(scenario, input.equals(event(6)) ? 6 : 7);
            doReturn(scenario.candidate() == Candidate.CONFLICT ? "other" : unresolvedDigest(event))
                .when(receipt)
                .inputDigest();
            return Optional.of(receipt);
        })
            .when(store)
            .inputReceipt(any(), any(), any(), any(), anyLong());
        var lease = new KeyedStateStore.Lease(
            HOLDER,
            1,
            key.digest(),
            PINS,
            OBSERVED.plus(Duration.ofMinutes(5)),
            scenario.candidate() == Candidate.CHANGED
                ? new KeyedStateStore.Snapshot(4, SAVED)
                : saved,
            List.of()
        );
        transcript.name(lease, "lease");
        doReturn(lease).when(store).acquire(any(), any(), any());
    }

    private static String unresolvedDigest(JsonNode event) {
        return VclCanonical.sha256("UNRESOLVED_SESSION_INPUT/1\n" + VclCanonical.encode(event));
    }

    private void stubWaits(MockedStatic<SessionAbsenceSchedule> waits, Scenario scenario) {
        var around = new VclWindowPlan.Window(OBSERVED.minusSeconds(60), OBSERVED.plusSeconds(60));
        var elsewhere = new VclWindowPlan.Window(BOUNDARY, BOUNDARY.plusSeconds(60));
        waits
            .when(() -> SessionAbsenceSchedule.window(any(), any(), anyBoolean()))
            .thenReturn(scenario.candidate() == Candidate.ELSEWHERE ? elsewhere : around);
        waits
            .when(() ->
                SessionAbsenceSchedule.schedule(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    anyBoolean(),
                    any()
                )
            )
            .thenAnswer(call -> {
                transcript.note("schedule", call.getArguments());
                KeyedStateStore.Transition unchanged = call.getArgument(3);
                if (scenario.candidate() == Candidate.ALREADY_SCHEDULED) {
                    return unchanged;
                }
                return new KeyedStateStore.Transition(
                    unchanged.inputId(),
                    unchanged.inputRevision(),
                    unchanged.inputDigest(),
                    unchanged.expectedRevision(),
                    unchanged.next(),
                    List.of(
                        new KeyedStateStore.Timer(
                            id(50),
                            KeyedStateStore.TimerKind.WAIT_TIMEOUT,
                            OBSERVED,
                            SAVED
                        )
                    ),
                    null
                );
            });
    }

    private void stubSessions(Scenario scenario) {
        doReturn(zones).when(compiled.sessions()).prepareZoneSession(any(), any());
        doReturn(windows).when(compiled.sessions()).prepareWindowSession(any(), any());
        var at = scenario.row() == Row.BEFORE_BOUNDARY ? BOUNDARY.minusSeconds(1) : OBSERVED;
        boolean included = scenario.row() != Row.EXCLUDED;
        var unresolved = Optional.of(
            new RuleSessionPreparation.UnresolvedSessionInput("s", "o", OBSERVED, 9, timing)
        );
        doReturn(unresolved).when(zones).unresolved(any());
        doReturn(unresolved).when(windows).unresolved(any());
        var routed = scenario.row() != Row.WITHOUT_ROUTE;
        doAnswer(call ->
            routed
                ? Optional.of(
                      new RuleSessionPreparation.SessionObservation<>(
                          key,
                          new VclZoneSessionKernel.Observation(
                              id(60),
                              at,
                              key,
                              ZONE,
                              included ? new SpatialFeatureSnapshot.Point(24.9, 60.1) : null,
                              null
                          ),
                          included
                      )
                  )
                : Optional.empty()
        )
            .when(zones)
            .route(any(), any());
        doAnswer(call ->
            routed
                ? Optional.of(
                      new RuleSessionPreparation.SessionObservation<>(
                          key,
                          new VclWindowSessionKernel.Observation(id(60), at, Map.of()),
                          included
                      )
                  )
                : Optional.empty()
        )
            .when(windows)
            .route(any(), any());
        var zoneSession = transcript.collaborator(DurableZoneSession.class, "zoneSession");
        doAnswer(call -> {
            ((Runnable) call.getArgument(6)).run();
            return zoneSession;
        })
            .when(zones)
            .durable(any(), any(), any(), any(), anyLong(), any(), any(), any(), any(), any());
        doAnswer(call -> {
            ((DurableZoneSession.Replay) call.getArgument(2)).read(BOUNDARY, OBSERVED);
            return null;
        })
            .when(zoneSession)
            .observe(any(), any(), any(), anyBoolean());
        var windowSession = transcript.collaborator(DurableWindowSession.class, "windowSession");
        doAnswer(call -> {
            ((Runnable) call.getArgument(3)).run();
            return windowSession;
        })
            .when(windows)
            .durable(any(), any(), any(), any(), any(), any(), any());
        doAnswer(call -> {
            ((DurableWindowSession.Replay) call.getArgument(2)).read(BOUNDARY, OBSERVED);
            return null;
        })
            .when(windowSession)
            .observe(any(), any(), any(), anyBoolean());
    }

    private void stubWindows(Scenario scenario) {
        doReturn(transcript.collaborator(VclSustainedPlan.class, "sustained"))
            .when(compiled.sustained())
            .prepareSustained(any(), any());
        doAnswer(call -> {
            ((Runnable) call.getArgument(6)).run();
            return null;
        })
            .when(compiled.sustained())
            .observeSustained(any(), any(), any(), any(), any(), any(), any());
        doReturn(batch)
            .when(compiled.windows())
            .prepareJournalWindowBatch(any(), any(), anyLong(), anyBoolean());
        doReturn(batch).when(lookups).journalAggregate(any());
        doReturn(compilation).when(lookups).compilation();
        doReturn(
            new RuleJournalWindowBatch.AggregateRoute(
                scenario.row() == Row.WITHOUT_ROUTE
                    ? null
                    : ScalarValue.known(new VclParser(), "{\"type\":\"TEXT\",\"value\":\"asset\"}"),
                List.of(
                    new VclWindowPlan.Window(OBSERVED, OBSERVED.plusSeconds(60)),
                    new VclWindowPlan.Window(BOUNDARY.minusSeconds(60), OBSERVED)
                )
            )
        )
            .when(batch)
            .route(any());
    }

    private static JsonNode event(Scenario scenario, int checkpoint) {
        return JsonNodeFactory.instance
            .objectNode()
            .put("checkpoint", Integer.toString(checkpoint))
            .put("inputEventId", event(checkpoint).toString())
            .put("eventTime", OBSERVED.toString())
            .put("recordedAt", OBSERVED.plusSeconds(checkpoint).toString());
    }

    private static UUID event(int checkpoint) {
        return id(70 + checkpoint);
    }

    private static UUID id(long value) {
        return new UUID(0, value);
    }
}

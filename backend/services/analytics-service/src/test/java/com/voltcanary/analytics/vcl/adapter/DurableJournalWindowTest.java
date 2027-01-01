package com.voltcanary.analytics.vcl.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.RuleStartCheckpoint;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.analytics.vcl.VclTimingPlan;
import com.voltcanary.analytics.vcl.VclWindowPlan;
import com.voltcanary.vcl.VclCaptureCoverageReason;
import com.voltcanary.vcl.VclCompilation;
import com.voltcanary.vcl.VclMetadata;
import com.voltcanary.vcl.VclParser;
import com.voltcanary.vcl.VclSourceCoverage;
import com.voltcanary.vcl.VclSourceCoverageStatus;
import com.voltcanary.vcl.VclSourceEventTimeBasis;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Pins the order of owner calls and the stored bytes of one durable journal window. */
class DurableJournalWindowTest {

    private static final String TRANSCRIPTS = "/vcl/journal-window.txt";
    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
    private static final VclWindowPlan.Window WINDOW = new VclWindowPlan.Window(
        START,
        START.plus(Duration.ofMinutes(16))
    );
    private static final Instant DUE = WINDOW.endExclusive().plus(Duration.ofMinutes(1));
    private static final UUID HOLDER = id(4);
    private static final UUID BINDING = id(20);
    private static final UUID PROOF = id(40);
    private static final String PROGRESS_SCOPE = "7".repeat(64);
    private static final long BYTE_BUDGET = 4096;
    private static final long SCHEMA_REVISION = 2;
    private static final long STATE_REVISION = 1;

    enum Step {
        STAGE,
        STAGE_AGAIN,
        STAGE_CHANGED,
        CONSUME,
        CONSUME_AGAIN,
        CONSUMED_BY_OTHER,
        DISCOVERED,
        DISCOVERED_CHANGED,
        WITHOUT_TIMER,
        STATE_CHANGED,
        COVERAGE_CHANGED,
    }

    /** A preview only measures; the other modes carry an alert intent and have to be final. */
    enum Mode {
        PREVIEW,
        PINNED,
        AUTOMATIC;

        boolean pinnedProof() {
            return this != AUTOMATIC;
        }
    }

    enum Proof {
        NONE,
        UNKNOWN,
        WITHOUT_EVENT_TIME,
        NOT_ACCEPTED,
        QUALIFIED,
        COMPOSITE,
        LATE_START,
        EARLY_END,
    }

    enum Verdict {
        MATCH,
        NO_MATCH,
        UNKNOWN,
    }

    record Scenario(Step step, Mode mode, Proof proof, Verdict verdict) {
        static Scenario of(String name) {
            var parts = name.split("/");
            return new Scenario(
                Step.valueOf(parts[0]),
                Mode.valueOf(parts[1]),
                Proof.valueOf(parts[2]),
                Verdict.valueOf(parts[3])
            );
        }
    }

    private final CallTranscript transcript = new CallTranscript();
    private final KeyedStateStore store = transcript.collaborator(KeyedStateStore.class, "store");
    private final VclTimingPlan timing = transcript.collaborator(VclTimingPlan.class, "timing");
    private final JournalWindowDecision decision = transcript.collaborator(
        JournalWindowDecision.class,
        "decision"
    );
    private int coverageReads;

    static Set<String> scenarios() throws IOException {
        return CallTranscript.recorded(TRANSCRIPTS).keySet();
    }

    @ParameterizedTest
    @MethodSource("scenarios")
    void keepsCallOrderAndStoredBytes(String scenario) throws IOException {
        assertEquals(
            CallTranscript.recorded(TRANSCRIPTS).get(scenario),
            run(Scenario.of(scenario))
        );
    }

    private String run(Scenario scenario) {
        stubRule(scenario);
        var window = window(scenario);
        transcript.name(window.key(), "key");
        var staged = staged(window);
        var due = stubStore(scenario, window, staged);
        return transcript.of(() -> {
            switch (scenario.step()) {
                case STAGE, STAGE_AGAIN, STAGE_CHANGED -> window.stage(HOLDER, BYTE_BUDGET);
                case DISCOVERED, DISCOVERED_CHANGED -> window.consumeDiscovered(
                    new KeyedStateStore.DueTimer(window.key(), window.pinsDigest(), due),
                    HOLDER
                );
                default -> window.consumeDue(HOLDER);
            }
        });
    }

    private void stubRule(Scenario scenario) {
        doReturn("9".repeat(64)).when(timing).digest();
        doReturn(
            Set.of(
                new VclCompilation.Dependency(
                    VclMetadata.Resource.BINDING,
                    BINDING,
                    SCHEMA_REVISION,
                    "d".repeat(64)
                )
            )
        )
            .when(timing)
            .requiredInputs();
        doAnswer(call -> {
            VclTimingPlan.Progress input = (
                (List<VclTimingPlan.Progress>) call.getArgument(0)
            ).getFirst();
            return input.trustedThrough() == null
                ? ScalarValue.unknown("TIMING_PROGRESS_UNKNOWN", List.of(BINDING))
                : timestamp(input.trustedThrough().minus(Duration.ofMinutes(1)));
        })
            .when(timing)
            .watermark(any(), any(), any());
        var verdict = JsonNodeFactory.instance.objectNode();
        if (scenario.verdict() == Verdict.UNKNOWN) {
            verdict.put("status", "UNKNOWN").put("reason", "INPUT_UNKNOWN");
        } else {
            verdict
                .put("status", "OK")
                .putObject("literal")
                .put("type", "BOOLEAN")
                .put("value", scenario.verdict() == Verdict.MATCH);
        }
        doReturn(verdict).when(decision).evaluate(any());
    }

    private DurableJournalWindow window(Scenario scenario) {
        var proof = scenario.mode().pinnedProof() && scenario.proof() != Proof.NONE ? PROOF : null;
        var recipe = new DurableJournalWindow.Recipe(
            "document",
            "aggregate",
            BINDING,
            SCHEMA_REVISION,
            new RuleStartCheckpoint.JournalCut("7", "1".repeat(64)),
            64,
            "asset",
            WINDOW,
            proof
        );
        var intent =
            scenario.mode() == Mode.PREVIEW
                ? null
                : new DurableJournalWindow.AlertIntent(
                      "b".repeat(64),
                      id(15),
                      3,
                      "4".repeat(64),
                      id(16),
                      "5".repeat(64),
                      "HIGH"
                  );
        return new DurableJournalWindow(
            store,
            source(scenario),
            JournalWindowIdentity.of(
                id(11),
                id(12),
                id(13),
                recipe,
                new JournalWindowIdentity.RulePins(
                    "a".repeat(64),
                    "9".repeat(64),
                    "8".repeat(64),
                    PROGRESS_SCOPE
                ),
                intent != null
            ),
            recipe,
            DUE,
            decision,
            new JournalWindowCoverage(timing, "6".repeat(64), PROGRESS_SCOPE, id(12), recipe),
            intent
        );
    }

    private JournalWindowSource source(Scenario scenario) {
        return new JournalWindowSource() {
            @Override
            public RuleCompilationSnapshot.WindowPreview preview(long byteBudget) {
                transcript.note("preview", byteBudget);
                return new RuleCompilationSnapshot.WindowPreview("2".repeat(64), text("early"));
            }

            @Override
            public UUID discoverProof() {
                transcript.note("discoverProof");
                return scenario.proof() == Proof.NONE ? null : PROOF;
            }

            @Override
            public VclSourceCoverage coverage(UUID proof) {
                transcript.note("coverage", proof);
                return DurableJournalWindowTest.coverage(scenario, ++coverageReads);
            }

            @Override
            public FinalInput finalInput(VclSourceCoverage proof) {
                transcript.note("finalInput", proof);
                return new FinalInput(
                    new RuleStartCheckpoint.JournalCut("8", "3".repeat(64)),
                    "c".repeat(64),
                    text("final")
                );
            }

            @Override
            public void authorize() {
                transcript.note("authorize");
            }

            @Override
            public KeyedStateStore.Receipt commit(
                KeyedStateStore.Key key,
                KeyedStateStore.Lease lease,
                KeyedStateStore.Transition transition,
                JdbcJournalWatermarks.Candidate watermark
            ) {
                transcript.note("commit", key, lease, transition, watermark);
                return new KeyedStateStore.Receipt(STATE_REVISION, false);
            }
        };
    }

    private KeyedStateStore.State staged(DurableJournalWindow window) {
        doReturn(Optional.empty()).when(store).inputReceipt(any(), any(), any(), any(), anyLong());
        var text = transcript.of(() -> window.stage(HOLDER, BYTE_BUDGET));
        var line = text
            .lines()
            .filter(value -> value.startsWith("commit("))
            .findFirst();
        String payload = line.orElseThrow();
        int start = payload.indexOf("{\"decision\"");
        int end = payload.indexOf("}, [Timer(", start) + 1;
        return KeyedStateStore.State.parse(payload.substring(start, end));
    }

    private KeyedStateStore.ScheduledTimer stubStore(
        Scenario scenario,
        DurableJournalWindow window,
        KeyedStateStore.State staged
    ) {
        var timerId = UUID.nameUUIDFromBytes((window.pinsDigest() + "\ntimer").getBytes());
        var due = new KeyedStateStore.ScheduledTimer(
            new KeyedStateStore.Timer(timerId, KeyedStateStore.TimerKind.WINDOW_CLOSE, DUE, staged),
            STATE_REVISION
        );
        var held = switch (scenario.step()) {
            case STATE_CHANGED, DISCOVERED_CHANGED -> new KeyedStateStore.ScheduledTimer(
                new KeyedStateStore.Timer(
                    timerId,
                    KeyedStateStore.TimerKind.WINDOW_CLOSE,
                    DUE,
                    KeyedStateStore.State.parse("{\"phase\":\"OTHER\"}")
                ),
                STATE_REVISION
            );
            default -> due;
        };
        var lease = new KeyedStateStore.Lease(
            HOLDER,
            1,
            window.key().digest(),
            window.pinsDigest(),
            DUE.plus(Duration.ofMinutes(5)),
            new KeyedStateStore.Snapshot(STATE_REVISION, staged),
            scenario.step() == Step.WITHOUT_TIMER ? List.of() : List.of(held)
        );
        transcript.name(lease, "lease");
        doReturn(lease).when(store).acquire(any(), any(), any());
        var receipt = Optional.of(
            new KeyedStateStore.InputReceipt(
                scenario.step() == Step.STAGE_AGAIN ? staged.digest() : "e".repeat(64),
                "e".repeat(64),
                "f".repeat(64),
                STATE_REVISION
            )
        );
        switch (scenario.step()) {
            case STAGE_AGAIN, STAGE_CHANGED, CONSUME_AGAIN -> doReturn(receipt)
                .when(store)
                .inputReceipt(any(), any(), any(), any(), anyLong());
            case CONSUMED_BY_OTHER -> doReturn(Optional.empty(), receipt)
                .when(store)
                .inputReceipt(any(), any(), any(), any(), anyLong());
            default -> {
            }
        }
        return due;
    }

    private static VclSourceCoverage coverage(Scenario scenario, int read) {
        if (scenario.proof() == Proof.UNKNOWN) {
            return new VclSourceCoverage(
                PROOF,
                id(1),
                id(30),
                VclSourceCoverageStatus.UNKNOWN,
                VclCaptureCoverageReason.PROOF_UNAVAILABLE,
                "7",
                null
            );
        }
        boolean changed = scenario.step() == Step.COVERAGE_CHANGED && read > 1;
        return new VclSourceCoverage(
            PROOF,
            id(1),
            id(30),
            VclSourceCoverageStatus.COVERED,
            null,
            changed ? "8" : "7",
            new VclSourceCoverage.Evidence(
                PROOF,
                id(1),
                new VclSourceCoverage.Position(id(50), "9"),
                scenario.proof() == Proof.LATE_START ? START.plusSeconds(1) : START,
                scenario.proof() == Proof.EARLY_END ? DUE.minusSeconds(1) : DUE,
                scenario.proof() == Proof.WITHOUT_EVENT_TIME
                    ? null
                    : VclSourceEventTimeBasis.SOURCE_EVENT_TIME_V1,
                scenario.proof() == Proof.COMPOSITE ? List.of(id(41), id(42)) : List.of()
            ),
            scenario.proof() == Proof.NOT_ACCEPTED ? null : DUE.plusSeconds(1)
        );
    }

    private static ScalarValue text(String value) {
        return ScalarValue.known(
            new VclParser(),
            "{\"type\":\"TEXT\",\"value\":\"" + value + "\"}"
        );
    }

    private static ScalarValue timestamp(Instant value) {
        return ScalarValue.known(
            new VclParser(),
            "{\"type\":\"INSTANT\",\"value\":\"" + value + "\"}"
        );
    }

    private static UUID id(long value) {
        return new UUID(0, value);
    }
}

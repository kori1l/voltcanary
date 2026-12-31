package com.voltcanary.analytics.vcl.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.RuleDeploymentState;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.analytics.vcl.VclDurationWitnessKernel;
import com.voltcanary.analytics.vcl.VclJournalInputPlan;
import com.voltcanary.analytics.vcl.VclSessionAbsenceKernel;
import com.voltcanary.analytics.vcl.VclSustainedPlan;
import com.voltcanary.analytics.vcl.VclTimingPlan;
import com.voltcanary.analytics.vcl.VclWindowPlan;
import com.voltcanary.analytics.vcl.VclWindowSessionKernel;
import com.voltcanary.vcl.VclCompilation;
import com.voltcanary.vcl.VclMetadata;
import com.voltcanary.vcl.VclObservationPage;
import com.voltcanary.vcl.VclParser;
import com.voltcanary.vcl.VclSourceCoverage;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.util.ReflectionTestUtils;

/** Pins how journal rows become the input of a session or a sustained condition. */
class JournalInputRowsTest {

    private static final String TRANSCRIPTS = "/vcl/journal-input-rows.txt";
    private static final Instant START = Instant.parse("2026-01-10T00:00:00Z");
    private static final Instant REPLAY = START.minus(Duration.ofDays(2));
    private static final VclWindowPlan.Window WINDOW = new VclWindowPlan.Window(
        START,
        START.plus(Duration.ofDays(40))
    );
    private static final UUID SUBJECT = id(1);
    private static final UUID OCCURRENCE = id(2);
    private static final UUID FILTER = id(3);
    private static final UUID PROOF = id(4);
    private static final String SCOPE = "f".repeat(64);
    private static final String CLOSED_AT = "50";
    private static final int FIRST_ROW = 20;
    private static final int ROWS_PER_PAGE = 2;
    private static final int PAGE_BYTES = 100;
    private static final int PREVIEW_BYTES = 350;

    private enum Known {
        SAME,
        OTHER,
        UNKNOWN,
    }

    enum Row {
        MATCHING(Known.SAME, Known.SAME, VclJournalInputPlan.Selection.INCLUDED),
        OTHER_SUBJECT(Known.OTHER, Known.SAME, VclJournalInputPlan.Selection.INCLUDED),
        OTHER_OCCURRENCE(Known.UNKNOWN, Known.OTHER, VclJournalInputPlan.Selection.INCLUDED),
        NO_SUBJECT(Known.UNKNOWN, Known.SAME, VclJournalInputPlan.Selection.INCLUDED),
        NO_OCCURRENCE(Known.SAME, Known.UNKNOWN, VclJournalInputPlan.Selection.INCLUDED),
        EXCLUDED(Known.SAME, Known.SAME, VclJournalInputPlan.Selection.EXCLUDED),
        NO_FILTER(Known.SAME, Known.SAME, VclJournalInputPlan.Selection.UNKNOWN),
        LATE(Known.SAME, Known.SAME, VclJournalInputPlan.Selection.INCLUDED),
        LATE_NO_SUBJECT(Known.UNKNOWN, Known.SAME, VclJournalInputPlan.Selection.INCLUDED),
        EARLY(Known.SAME, Known.SAME, VclJournalInputPlan.Selection.INCLUDED),
        EARLY_NO_SUBJECT(Known.UNKNOWN, Known.SAME, VclJournalInputPlan.Selection.INCLUDED),
        EARLY_NO_FILTER(Known.SAME, Known.SAME, VclJournalInputPlan.Selection.UNKNOWN),
        EARLY_LATE_NO_FILTER(Known.SAME, Known.SAME, VclJournalInputPlan.Selection.UNKNOWN),
        SECOND_INTERVAL(Known.SAME, Known.SAME, VclJournalInputPlan.Selection.INCLUDED),
        REPEATED(Known.SAME, Known.SAME, VclJournalInputPlan.Selection.INCLUDED),
        TOO_LARGE(Known.SAME, Known.SAME, VclJournalInputPlan.Selection.INCLUDED);

        private final Known subject;
        private final Known occurrence;
        private final VclJournalInputPlan.Selection selection;

        Row(Known subject, Known occurrence, VclJournalInputPlan.Selection selection) {
            this.subject = subject;
            this.occurrence = occurrence;
            this.selection = selection;
        }
    }

    enum Read {
        SESSION_AT_CLOSE,
        SESSION_WITH_PROOF,
        SESSION_WITH_EVENT_TIME_PROOF,
        SESSION_SPECULATIVE,
        SESSION_REPLAY,
        SUSTAINED_PREVIEW,
        SUSTAINED_HISTORY,
    }

    private final CallTranscript transcript = new CallTranscript();
    private int rowsPerPage = ROWS_PER_PAGE;
    private final SourceCaptureSnapshot journal = transcript.collaborator(
        SourceCaptureSnapshot.class,
        "journal"
    );
    private final RuleCompilationSnapshot snapshot = transcript.collaborator(
        RuleCompilationSnapshot.class,
        "snapshot"
    );
    private final KeyedStateStore.Key key = new KeyedStateStore.Key(
        id(11),
        id(12),
        id(13),
        VclWindowSessionKernel.identity(text(Known.SAME.name())),
        VclWindowSessionKernel.identity(text(Known.SAME.name()))
    );

    static Set<String> scenarios() throws IOException {
        return CallTranscript.recorded(TRANSCRIPTS).keySet();
    }

    @ParameterizedTest
    @MethodSource("scenarios")
    void keepsTheInputOfEveryRow(String scenario) throws IOException {
        assertEquals(CallTranscript.recorded(TRANSCRIPTS).get(scenario), read(scenario));
    }

    @ParameterizedTest
    @CsvSource({
        "SESSION_AT_CLOSE, WITNESS_INPUT_LIMIT",
        "SESSION_REPLAY, SESSION_REPLAY_INPUT_LIMIT",
        "SUSTAINED_PREVIEW, WITNESS_INPUT_LIMIT",
        "SUSTAINED_HISTORY, WITNESS_INPUT_LIMIT",
    })
    void refusesMoreRowsThanOneEvaluationMayHold(Read read, String code) {
        rowsPerPage = VclDurationWitnessKernel.MAX_INPUTS + 1;
        var rows = String.join("+", Collections.nCopies(rowsPerPage, Row.MATCHING.name()));
        var calls = read(read + "/" + rows);
        assertEquals("failed " + code, calls.substring(calls.lastIndexOf('\n') + 1));
    }

    private String read(String scenario) {
        var parts = scenario.split("/");
        var read = Read.valueOf(parts[0]);
        var rows = Arrays.stream(parts[1].split("\\+")).map(Row::valueOf).toList();
        stubJournal(rows);
        var sessions = new RuleSessionPreparation(snapshot);
        var sustained = new RuleSustainedPreparation(snapshot);
        return transcript.of(() -> {
            switch (read) {
                case SESSION_REPLAY -> transcript.note(
                    "rows",
                    sessions.sessionReplayRows(journal, deployment(), REPLAY, end(), row ->
                        Optional.of(row.path("inputEventId").textValue())
                    )
                );
                case SUSTAINED_HISTORY -> transcript.note(
                    "rows",
                    sustained
                        .sustainedHistory(journal, sustainedPlan(), key, START, end())
                        .stream()
                        .map(VclSustainedPlan.Sample::id)
                        .toList()
                );
                case SUSTAINED_PREVIEW -> {
                    var preview = sustained.previewSustained(
                        sustainedPlan(),
                        journal,
                        key,
                        WINDOW,
                        PREVIEW_BYTES
                    );
                    transcript.note("preview", preview);
                }
                default -> {
                    var input = sessions.readSessionAbsenceInput(
                        sessionPlan(),
                        key,
                        end(),
                        REPLAY,
                        WINDOW,
                        CLOSED_AT,
                        proof(read),
                        read == Read.SESSION_SPECULATIVE
                    );
                    noteSession(input);
                }
            }
        });
    }

    private static UUID proof(Read read) {
        return switch (read) {
            case SESSION_WITH_PROOF -> PROOF;
            case SESSION_WITH_EVENT_TIME_PROOF -> id(5);
            default -> null;
        };
    }

    private void noteSession(RuleSessionPreparation.SessionAbsenceInput input) {
        var cut = input.cut();
        transcript.note(
            "input",
            cut.binding(),
            cut.schemaRevision(),
            cut.snapshot(),
            cut.generation(),
            cut.throughCheckpoint(),
            input.proof(),
            input.lastRelevantCheckpoint()
        );
        transcript.note(
            "unresolved",
            cut.unresolvedIdentity(),
            cut.unresolvedFilter(),
            cut.correctionRequired()
        );
        for (var row : cut.observations()) {
            transcript.note("sample", row.id(), row.at(), row.recordedAt(), row.fields().size());
        }
    }

    private void stubJournal(List<Row> rows) {
        ReflectionTestUtils.setField(
            snapshot,
            "journals",
            Map.of(new SourceBindingSnapshots.Target(id(6), 2), journal)
        );
        ReflectionTestUtils.setField(snapshot, "scope", SCOPE);
        doReturn(key.accountId()).when(journal).accountId();
        doReturn(journal).when(journal).atCheckpoint(any());
        doReturn(journal).when(journal).atCurrentHead();
        doReturn(journal).when(journal).forFinalization(any());
        doReturn("2").when(journal).generationStartCheckpoint();
        doReturn("99").when(journal).capturedHeadCheckpoint();
        doReturn(id(7)).when(journal).snapshotId();
        doReturn(id(8)).when(journal).inputGeneration();
        doReturn("c".repeat(64)).when(journal).cutDigest();
        doAnswer(call -> {
            var proof = mock(VclSourceCoverage.class, "proof");
            doReturn(!PROOF.equals(call.getArgument(0)))
                .when(proof)
                .qualifiesEventTime();
            return proof;
        })
            .when(journal)
            .coverage(any(), any(), any(), anyBoolean());
        doAnswer(call -> page(rows, call.getArgument(0), call.getArgument(2), call.getArgument(3)))
            .when(journal)
            .readPage(any(), anyInt(), any(), any());
    }

    /** The page after a checkpoint; the checkpoint of a next page is its offset with a prefix. */
    private VclObservationPage page(List<Row> rows, String after, Instant from, Instant to) {
        var events = new ArrayList<JsonNode>();
        boolean large = false;
        for (int index = 0; index < rows.size(); index++) {
            var event = event(rows.get(index), index);
            var at = Instant.parse(event.path("eventTime").textValue());
            if (at.isBefore(from) || !at.isBefore(to)) {
                continue;
            }
            events.add(event);
            large |= rows.get(index) == Row.TOO_LARGE;
        }
        int offset = after.startsWith("next") ? Integer.parseInt(after.substring(4)) : 0;
        int next = Math.min(events.size(), offset + rowsPerPage);
        var page = mock(VclObservationPage.class);
        doReturn(events.subList(offset, next)).when(page).observations();
        doReturn(
            new byte[large
                ? (int) RuleCompilationSnapshot.MAX_RETAINED_WINDOW_BYTES + 1
                : PAGE_BYTES]
        )
            .when(page)
            .bytes();
        doReturn(next < events.size())
            .when(page)
            .hasMore();
        doReturn("next" + next)
            .when(page)
            .nextCheckpoint();
        return page;
    }

    private static JsonNode event(Row row, int index) {
        var name = row.name();
        var at = START.plus(Duration.ofMinutes(index));
        if (name.startsWith("EARLY")) {
            at = REPLAY.plus(Duration.ofMinutes(index));
        }
        if (row == Row.SECOND_INTERVAL) {
            at = START.plus(Duration.ofDays(38));
        }
        var event = JsonNodeFactory.instance
            .objectNode()
            .put("inputEventId", id(FIRST_ROW + (row == Row.REPEATED ? 0 : index)).toString())
            .put("checkpoint", Integer.toString((name.contains("LATE") ? 60 : 10) + index))
            .put("eventTime", at.toString())
            .put("recordedAt", at.plusSeconds(1).toString());
        var fields = event.putArray("fields");
        field(fields, SUBJECT, row.subject);
        field(fields, OCCURRENCE, row.occurrence);
        fields
            .addObject()
            .put("fieldId", FILTER.toString())
            .put("type", "TEXT")
            .put("knowledge", "KNOWN")
            .put("value", row.selection.name());
        return event;
    }

    private static void field(ArrayNode fields, UUID id, Known known) {
        fields
            .addObject()
            .put("fieldId", id.toString())
            .put("type", "TEXT")
            .put("knowledge", known == Known.UNKNOWN ? "UNKNOWN" : "KNOWN")
            .put("value", known == Known.UNKNOWN ? null : known.name());
    }

    private static VclJournalInputPlan.Selection selection(Map<UUID, ScalarValue> fields) {
        return VclJournalInputPlan.Selection.valueOf(
            fields.get(FILTER).literal().path("value").textValue()
        );
    }

    private VclSessionAbsenceKernel.Plan sessionPlan() {
        var timing = mock(VclTimingPlan.class);
        doAnswer(call -> call.<Instant>getArgument(0).plusSeconds(30))
            .when(timing)
            .windowCloseDueAt(any());
        var input = mock(VclJournalInputPlan.class);
        doAnswer(call -> selection(call.getArgument(0)))
            .when(input)
            .select(any());
        return new VclSessionAbsenceKernel.Plan(
            SCOPE,
            "d".repeat(64),
            null,
            null,
            new VclCompilation.Dependency(VclMetadata.Resource.BINDING, id(6), 2, "e".repeat(64)),
            timing,
            null,
            null,
            null,
            SUBJECT,
            OCCURRENCE,
            1,
            input
        );
    }

    private VclSustainedPlan sustainedPlan() {
        var plan = mock(VclSustainedPlan.class);
        doReturn(SUBJECT).when(plan).subjectField();
        doReturn("9".repeat(64)).when(plan).digest();
        doAnswer(
            call ->
                selection(call.<VclSustainedPlan.Sample>getArgument(0).fields()) ==
                VclJournalInputPlan.Selection.EXCLUDED
        )
            .when(plan)
            .excludes(any());
        doAnswer(call -> {
            List<VclSustainedPlan.Sample> rows = call.getArgument(2);
            var ids = rows.stream().map(VclSustainedPlan.Sample::id).toList();
            transcript.note(
                "episodes",
                call.getArgument(0),
                call.getArgument(1),
                ids,
                call.getArgument(3)
            );
            var result = new VclDurationWitnessKernel.Result(
                text("held"),
                7,
                SUBJECT,
                SUBJECT,
                ids
            );
            return new VclDurationWitnessKernel.Episodes(result, List.of());
        })
            .when(plan)
            .episodes(any(), any(), any(), any());
        return plan;
    }

    private RuleDeployment deployment() {
        return new RuleDeployment(
            id(10),
            key.accountId(),
            key.ruleId(),
            key.deploymentEpoch(),
            id(14),
            "b".repeat(64),
            id(15),
            RuleDeploymentState.ACTIVE,
            1,
            null,
            new RuleDeployment.CutoverStart(null, START.minusSeconds(60), "c".repeat(64)),
            null
        );
    }

    private static Instant end() {
        return WINDOW.endExclusive();
    }

    private static ScalarValue text(String value) {
        return ScalarValue.known(
            new VclParser(),
            JsonNodeFactory.instance.objectNode().put("type", "TEXT").put("value", value).toString()
        );
    }

    private static UUID id(long value) {
        return new UUID(0, value);
    }
}

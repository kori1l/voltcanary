package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.analytics.vcl.VclSessionAbsenceKernel;
import com.voltcanary.analytics.vcl.adapter.WorkerSessionReplay.Replay;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclParser;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/** The measure of a replayed session and the alert that follows from it. */
record SessionAbsenceOutputs(KeyedStateStore.Output measure, KeyedStateStore.Output alert) {
    /** What the decision means for the alert of this session. */
    private record Effect(
        DurableJournalWindow.AlertIntent intent,
        boolean retraction,
        UUID nextBasis
    ) {}

    static SessionAbsenceOutputs of(
        ClosedSession session,
        JdbcKeyedStateStore store,
        Replay replay
    ) {
        var absence = replay.waiting()
            ? ScalarValue.unknown("SESSION_SOURCE_IDLE", List.of())
            : replay.result().absence();
        var measure = measure(session.recipe(), replay, absence);
        String pins = session.due().pinsDigest();
        String purpose =
            session.recipe().previous() == null
                ? "measure"
                : "measure:" + session.recipe().trigger();
        UUID measureId = SessionAbsenceSchedule.id(pins, purpose);
        var effect = decide(session, store, replay, absence, measureId);
        measure.put(
            "alertBasis",
            effect.nextBasis() == null ? null : effect.nextBasis().toString()
        );
        var output = new KeyedStateStore.Output(
            measureId,
            KeyedStateStore.OutputKind.MEASURE,
            null,
            KeyedStateStore.State.parse(VclCanonical.encode(measure))
        );
        if (effect.intent() == null) {
            return new SessionAbsenceOutputs(output, null);
        }
        UUID alertId = SessionAbsenceSchedule.id(pins, "alert:" + purpose);
        return new SessionAbsenceOutputs(
            output,
            alert(session, effect, alertId, output, measure, replay)
        );
    }

    List<KeyedStateStore.Output> stored() {
        return alert == null ? List.of(measure) : List.of(measure, alert);
    }

    private static ObjectNode measure(
        SessionAbsenceSchedule.Recipe recipe,
        Replay replay,
        ScalarValue absence
    ) {
        var cut = replay.facts().cut();
        var measure = JsonNodeFactory.instance
            .objectNode()
            .put("profile", SessionAbsenceSchedule.MEASURE)
            .put("node", recipe.node())
            .put("checkpoint", cut.throughCheckpoint())
            .put("closingCheckpoint", recipe.checkpoint())
            .put("status", absence.status().name())
            .put("reason", absence.reason());
        if (recipe.previous() != null) {
            measure.put("supersedes", recipe.previous().toString());
        }
        measure.set("literal", absence.literal());
        if (cut.correctionRequired() != null) {
            measure.put("lateObservation", cut.correctionRequired().toString());
        }
        var evidence = measure.putArray("evidence");
        absence.evidence().forEach(id -> evidence.add(id.toString()));
        if (replay.coverage() != null) {
            measure.put("proof", replay.coverage().proofId().toString());
        }
        String coverageDigest = replay.coverageDigest();
        if (coverageDigest != null) {
            measure.put("coverageDigest", coverageDigest);
        }
        describe(replay.result(), measure);
        return measure;
    }

    /** The boundary and the observations that the answer rests on. */
    private static void describe(VclSessionAbsenceKernel.Result result, ObjectNode measure) {
        if (result.window() != null) {
            measure
                .put("sessionStart", result.window().startInclusive().toString())
                .put("sessionEnd", result.window().endExclusive().toString())
                .put("entryObservation", result.entry().toString())
                .put("exitObservation", result.exit().toString());
        }
        if (witnessed(result)) {
            measure
                .put("firstWitness", result.witness().firstObservationId().toString())
                .put("lastWitness", result.witness().lastObservationId().toString())
                .put("coveredDurationUs", Long.toString(result.witness().coveredDurationUs()));
        }
        if (!result.positionWitnesses().isEmpty()) {
            var positions = measure.putArray("positionWitnesses");
            result.positionWitnesses().forEach(id -> positions.add(id.toString()));
        }
    }

    private static boolean witnessed(VclSessionAbsenceKernel.Result result) {
        return result.witness() != null && result.witness().firstObservationId() != null;
    }

    /** Only a covered answer may open an alert, or retract the one of an earlier measure. */
    private static Effect decide(
        ClosedSession session,
        JdbcKeyedStateStore store,
        Replay replay,
        ScalarValue absence,
        UUID measureId
    ) {
        UUID basis = alertBasis(store, session.due(), session.recipe());
        boolean covered =
            replay.result().window() != null &&
            replay.coverageDigest() != null &&
            absence.status() == ScalarValue.Status.OK;
        boolean matched = covered && absence.literal().path("value").booleanValue();
        boolean retraction = covered && !matched && basis != null && witnessed(replay.result());
        if (!matched && !retraction) {
            return new Effect(null, false, basis);
        }
        var intent = session
            .snapshot()
            .sessions()
            .sessionAlertIntent(session.recipe().node(), session.active().bundleDigest())
            .orElseThrow(() -> new VclException("SESSION_ALERT_INTENT_CHANGED", ""));
        return new Effect(intent, retraction, matched ? measureId : null);
    }

    private static KeyedStateStore.Output alert(
        ClosedSession session,
        Effect effect,
        UUID alertId,
        KeyedStateStore.Output output,
        ObjectNode measure,
        Replay replay
    ) {
        var input = session.input();
        String profile = effect.retraction()
            ? SessionAlertProposal.RETRACTION
            : session.recipe().previous() == null
              ? SessionAlertProposal.PROFILE
              : SessionAlertProposal.CORRECTION;
        return SessionAlertProposal.createSession(
            session.due().key(),
            alertId,
            output,
            replay.result().window(),
            effect.intent(),
            input.target().id(),
            input.target().revision(),
            replay.coverage(),
            replay.coverageDigest(),
            profile,
            measure,
            input.policy().observationReferenceLimit()
        );
    }

    private static UUID alertBasis(
        JdbcKeyedStateStore store,
        KeyedStateStore.DueTimer due,
        SessionAbsenceSchedule.Recipe recipe
    ) {
        if (recipe.previous() == null) {
            return null;
        }
        var prior = store.inspectOutput(due.key(), due.pinsDigest(), recipe.previous()).output();
        var measure = new VclParser().readJson(
            prior.payload().payload().getBytes(StandardCharsets.UTF_8)
        );
        if (
            prior.kind() != KeyedStateStore.OutputKind.MEASURE ||
            !SessionAbsenceSchedule.MEASURE.equals(measure.path("profile").textValue()) ||
            !recipe.node().equals(measure.path("node").textValue())
        ) {
            throw new VclException("SESSION_MEASURE_CHANGED", "");
        }
        var basis = measure.path("alertBasis");
        return basis.isTextual() ? WorkerRuleCompilationSnapshots.uuid(basis.textValue()) : null;
    }
}

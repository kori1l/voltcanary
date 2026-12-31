package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.analytics.vcl.adapter.IntervalWindowEvaluator.Evaluation;
import com.voltcanary.analytics.vcl.adapter.RuleIntervalPreparation.IntervalFinalization;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclObservationReadiness;
import java.util.List;
import java.util.UUID;

/** The measure of a proven or idle interval window and the alert that follows from it. */
record IntervalWindowOutputs(KeyedStateStore.Output measure, KeyedStateStore.Output alert) {
    /** What the decision means for the alert of this window. */
    private record Effect(
        DurableJournalWindow.AlertIntent intent,
        boolean retract,
        UUID alertBasis
    ) {}

    static IntervalWindowOutputs of(
        DueIntervalWindow window,
        JdbcKeyedStateStore store,
        Evaluation evaluation
    ) {
        var finalization = evaluation == null ? null : evaluation.finalization();
        boolean complete = window.completedBy(finalization);
        var result =
            finalization == null
                ? ScalarValue.unknown("WINDOW_SOURCE_IDLE", List.of())
                : finalization.result().localValue();
        var measure = measure(window, finalization, result, complete);
        var effect = decide(window, store, evaluation, result, complete, measure);
        var output = output(window, effect, complete, measure);
        return new IntervalWindowOutputs(
            output,
            effect.intent() == null ? null : alert(window, effect, output, finalization, complete)
        );
    }

    List<KeyedStateStore.Output> stored() {
        return alert == null ? List.of(measure) : List.of(measure, alert);
    }

    private static ObjectNode measure(
        DueIntervalWindow window,
        IntervalFinalization finalization,
        ScalarValue result,
        boolean complete
    ) {
        var recipe = window.recipe();
        var measure = JsonNodeFactory.instance
            .objectNode()
            .put("profile", IntervalWindowSchedule.MEASURE)
            .put("node", recipe.node())
            .put("finalized", complete && finalization != null)
            .put("windowStart", recipe.window().startInclusive().toString())
            .put("windowEnd", recipe.window().endExclusive().toString())
            .put("status", result.status().name())
            .put("reason", result.reason());
        if (finalization == null) {
            long head = VclObservationReadiness.checkpoint(
                window.input().start().capturedHeadCheckpoint()
            );
            measure.put("checkpoint", Long.toString(Math.max(recipe.minimumCheckpoint(), head)));
        } else {
            measure
                .put("inputDigest", finalization.result().inputDigest())
                .put("cutDigest", finalization.cutDigest())
                .put("checkpoint", finalization.checkpoint())
                .put("proof", finalization.proof().proofId().toString())
                .put("coverageDigest", finalization.proof().eventTimeDigest());
        }
        if (!complete) {
            measure.put("measuredThrough", finalization.measuredThrough().toString());
        }
        if (window.prior() != null) {
            measure.put("supersedes", recipe.previousFinal().toString());
            var references = window.prior().referenceOverride();
            if (references != null) {
                measure.set("referenceOverride", references);
            }
        }
        measure.set("literal", result.literal());
        var evidence = measure.putArray("evidence");
        result.evidence().forEach(id -> evidence.add(id.toString()));
        return measure;
    }

    /** Adds the decision to the measure and works out whether it opens or retracts an alert. */
    private static Effect decide(
        DueIntervalWindow window,
        JdbcKeyedStateStore store,
        Evaluation evaluation,
        ScalarValue result,
        boolean complete,
        ObjectNode measure
    ) {
        var recipe = window.recipe();
        UUID basis = window.prior() == null ? recipe.earlyMeasure() : window.prior().alertBasis();
        if (evaluation == null || window.subject() == null) {
            return new Effect(null, false, basis);
        }
        var verdict = evaluation.decision().of(window.subject(), result, complete);
        measure.set("decision", verdict);
        if (
            result.status() != ScalarValue.Status.OK ||
            !ScalarValue.Status.OK.matches(verdict.path("status")) ||
            !verdict.at("/literal/value").isBoolean()
        ) {
            return new Effect(null, false, basis);
        }
        boolean matched = verdict.at("/literal/value").booleanValue();
        boolean retract = complete && !matched && basis != null;
        if (!matched && !retract) {
            return new Effect(null, false, basis);
        }
        if (retract && window.prior() == null) {
            requireEarlyMatch(store, window.due(), recipe);
            measure.put("supersedes", recipe.earlyMeasure().toString());
        }
        var intent = window
            .snapshot()
            .sessions()
            .sessionAlertIntent(verdict.path("nodeId").textValue(), window.active().bundleDigest())
            .orElseThrow(() -> new VclException("EVALUATOR_PROFILE_UNAVAILABLE", ""));
        return new Effect(intent, retract, retract ? null : basis);
    }

    private static KeyedStateStore.Output output(
        DueIntervalWindow window,
        Effect effect,
        boolean complete,
        ObjectNode measure
    ) {
        var recipe = window.recipe();
        UUID id = window.id(
            recipe.previousFinal() != null
                ? "corrected-measure:" + recipe.previousFinal()
                : complete
                  ? "measure"
                  : "prefix-measure:" + recipe.prefixIndex()
        );
        UUID basis = effect.intent() != null && !effect.retract() ? id : effect.alertBasis();
        if (basis != null) {
            measure.put("alertBasis", basis.toString());
        }
        return new KeyedStateStore.Output(
            id,
            KeyedStateStore.OutputKind.MEASURE,
            null,
            KeyedStateStore.State.parse(VclCanonical.encode(measure))
        );
    }

    private static KeyedStateStore.Output alert(
        DueIntervalWindow window,
        Effect effect,
        KeyedStateStore.Output measure,
        IntervalFinalization finalization,
        boolean complete
    ) {
        var recipe = window.recipe();
        var target = window.input().target();
        if (!complete) {
            return SessionAlertProposal.createIntervalPrefix(
                window.due().key(),
                window.id("prefix-alert:" + recipe.prefixIndex()),
                measure,
                recipe.window(),
                effect.intent(),
                target.id(),
                target.revision(),
                finalization.proof(),
                finalization.proof().eventTimeDigest(),
                finalization.measuredThrough(),
                window.aggregate()
            );
        }
        boolean corrected = recipe.previousFinal() != null;
        return SessionAlertProposal.create(
            window.due().key(),
            window.id(corrected ? "corrected-alert:" + recipe.previousFinal() : "alert"),
            measure,
            recipe.window(),
            effect.intent(),
            target.id(),
            target.revision(),
            finalization.proof(),
            finalization.proof().eventTimeDigest(),
            alertProfile(window.aggregate(), effect.retract(), corrected)
        );
    }

    private static String alertProfile(boolean aggregate, boolean retract, boolean corrected) {
        if (aggregate) {
            if (retract) {
                return SessionAlertProposal.AGGREGATE_RETRACTION;
            }
            return corrected
                ? SessionAlertProposal.AGGREGATE_CORRECTION
                : SessionAlertProposal.AGGREGATE;
        }
        if (retract) {
            return SessionAlertProposal.INTERVAL_RETRACTION;
        }
        return corrected ? SessionAlertProposal.INTERVAL_CORRECTION : SessionAlertProposal.INTERVAL;
    }

    /** A retraction is allowed only when the early measure really reported a match. */
    private static void requireEarlyMatch(
        JdbcKeyedStateStore store,
        KeyedStateStore.DueTimer due,
        IntervalWindowSchedule.Recipe recipe
    ) {
        var output = store
            .inspectOutput(due.key(), due.pinsDigest(), recipe.earlyMeasure())
            .output();
        var earlier = DueIntervalWindow.measure(output);
        DueIntervalWindow.requireSchedule(
            output.kind() == KeyedStateStore.OutputKind.MEASURE &&
                IntervalWindowSchedule.MEASURE.equals(earlier.path("profile").textValue()) &&
                recipe.node().equals(earlier.path("node").textValue()) &&
                DueIntervalWindow.measures(earlier, recipe.window()) &&
                earlier.path("finalized").isBoolean() &&
                !earlier.path("finalized").booleanValue() &&
                ScalarValue.Status.OK.matches(earlier.at("/decision/status")) &&
                earlier.at("/decision/literal/value").isBoolean() &&
                earlier.at("/decision/literal/value").booleanValue()
        );
    }
}

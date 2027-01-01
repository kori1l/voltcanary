package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.analytics.vcl.VclWindowPlan;
import com.voltcanary.analytics.vcl.adapter.RuleIntervalPreparation.IntervalFinalization;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclParser;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** A due interval window whose schedule was found to match the deployment. */
record DueIntervalWindow(
    RuleDeployment active,
    ReviewedInput input,
    KeyedStateStore.DueTimer due,
    IntervalWindowSchedule.Recipe recipe,
    RuleCompilationSnapshot snapshot,
    ScalarValue subject,
    Prior prior,
    IntervalWindowEvaluator evaluator
) {
    private static final String SCHEDULE_CHANGED = "INTERVAL_SCHEDULE_CHANGED";

    /** The final measure that this run corrects. */
    record Prior(UUID id, JsonNode measure) {
        JsonNode referenceOverride() {
            return measure.get("referenceOverride");
        }

        UUID alertBasis() {
            if (measure.path("alertBasis").isTextual()) {
                return UUID.fromString(measure.path("alertBasis").textValue());
            }
            return measure.at("/decision/literal/value").booleanValue() ? id : null;
        }
    }

    static DueIntervalWindow open(
        WorkerRuleCompilationSnapshots ownerContext,
        RuleDeployment candidate,
        JdbcKeyedStateStore store,
        KeyedStateStore.DueTimer due,
        VclCompiler compiler
    ) {
        var active = ownerContext.current(candidate);
        var input = ownerContext.reviewedInput(active);
        var recipe = IntervalWindowSchedule.recipe(due.scheduled().timer().payload());
        boolean aggregate =
            recipe.node().equals(input.nodes().aggregate()) && input.nodes().interval() == null;
        requireSchedule(
            (aggregate || recipe.node().equals(input.nodes().interval())) &&
                matches(active, input, due, recipe)
        );
        var snapshot = input.snapshot(input.start());
        var restored = input.references() ? ownerContext.windowReferences(active, compiler) : null;
        var evaluator = evaluator(snapshot, restored, compiler, recipe.node(), aggregate);
        var subject =
            recipe.subjectLiteral() == null
                ? null
                : ScalarValue.known(new VclParser(), recipe.subjectLiteral());
        requireSchedule(
            subject == null || due.key().subjectDigest().equals(evaluator.subjectDigest(subject))
        );
        evaluator.requireMeasurable(subject, recipe);
        requireSchedule(recipe.planDigest().equals(evaluator.planDigest()));
        var prior = recipe.previousFinal() == null ? null : prior(store, due, recipe);
        if (prior != null && prior.referenceOverride() != null) {
            if (restored == null || ownerContext.checkpoints == null) {
                throw new VclException("INTERVAL_REFERENCE_CHANGED", "");
            }
            var corrected = ownerContext.checkpoints.restoreWindowReferences(
                active,
                compiler,
                RuleStartCheckpointRecipe.referencePins(prior.referenceOverride())
            );
            evaluator = evaluator(snapshot, corrected, compiler, recipe.node(), aggregate);
        }
        return new DueIntervalWindow(
            active,
            input,
            due,
            recipe,
            snapshot,
            subject,
            prior,
            evaluator
        );
    }

    private static boolean matches(
        RuleDeployment active,
        ReviewedInput input,
        KeyedStateStore.DueTimer due,
        IntervalWindowSchedule.Recipe recipe
    ) {
        var key = due.key();
        return (
            recipe.generation().equals(input.start().inputGeneration()) &&
            key.occurrenceDigest().equals(IntervalWindowSchedule.occurrence(recipe.window())) &&
            due.pinsDigest().equals(IntervalWindowSchedule.pins(key, active, recipe)) &&
            due.scheduled().timer().equals(IntervalWindowSchedule.timer(due.pinsDigest(), recipe))
        );
    }

    private static IntervalWindowEvaluator evaluator(
        RuleCompilationSnapshot snapshot,
        RuleCompilationSnapshots.PreparedStart restored,
        VclCompiler compiler,
        String node,
        boolean aggregate
    ) {
        if (!aggregate) {
            return restored == null
                ? new IntervalWindowEvaluator.DirectUnion(snapshot, compiler, node)
                : new IntervalWindowEvaluator.ReferencedUnion(restored.lookups(), node);
        }
        return restored == null
            ? new IntervalWindowEvaluator.Aggregate(
                  snapshot
                      .windows()
                      .prepareJournalWindowBatch(
                          compiler,
                          node,
                          RuleJournalWindowBatch.MEMBERSHIP_BUDGET,
                          true
                      ),
                  () -> snapshot.compile(compiler)
              )
            : new IntervalWindowEvaluator.Aggregate(
                  restored.lookups().journalAggregate(node),
                  restored.lookups()::compilation
              );
    }

    private static Prior prior(
        JdbcKeyedStateStore store,
        KeyedStateStore.DueTimer due,
        IntervalWindowSchedule.Recipe recipe
    ) {
        var output = store
            .inspectOutput(due.key(), due.pinsDigest(), recipe.previousFinal())
            .output();
        var measure = measure(output);
        requireSchedule(
            output.kind() == KeyedStateStore.OutputKind.MEASURE &&
                IntervalWindowSchedule.terminalMeasure(measure) &&
                measures(measure, recipe.window())
        );
        return new Prior(output.id(), measure);
    }

    boolean aggregate() {
        return evaluator instanceof IntervalWindowEvaluator.Aggregate;
    }

    UUID id(String purpose) {
        return IntervalWindowSchedule.id(due.pinsDigest(), purpose);
    }

    /** An idle source also completes the window: no later row is expected. */
    boolean completedBy(IntervalFinalization finalization) {
        return (
            finalization == null ||
            finalization.measuredThrough().equals(recipe.window().endExclusive())
        );
    }

    static JsonNode measure(KeyedStateStore.Output output) {
        return new VclParser().readJson(
            output.payload().payload().getBytes(StandardCharsets.UTF_8)
        );
    }

    static boolean measures(JsonNode measure, VclWindowPlan.Window window) {
        return (
            window.startInclusive().toString().equals(measure.path("windowStart").textValue()) &&
            window.endExclusive().toString().equals(measure.path("windowEnd").textValue())
        );
    }

    static void requireSchedule(boolean valid) {
        if (!valid) {
            throw new VclException(SCHEDULE_CHANGED, "");
        }
    }
}

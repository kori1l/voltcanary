package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.analytics.vcl.VclWindowSessionKernel;
import com.voltcanary.analytics.vcl.adapter.RuleIntervalPreparation.IntervalFinalization;
import com.voltcanary.vcl.VclCompilation;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/** The operator behind one interval schedule: what it proves and how its result is decided. */
interface IntervalWindowEvaluator {
    /** Finds the coverage proof of a source range, or null while there is none. */
    interface ProofSearch extends BiFunction<Instant, Instant, UUID> {}

    /** A covered result together with the decision of the rule on it. */
    record Evaluation(IntervalFinalization finalization, Decision decision) {}

    @FunctionalInterface
    interface Decision {
        JsonNode of(ScalarValue subject, ScalarValue result, boolean complete);
    }

    String subjectDigest(ScalarValue subject);

    /** Refuses a schedule whose subject or prefix the operator cannot measure. */
    void requireMeasurable(ScalarValue subject, IntervalWindowSchedule.Recipe recipe);

    String planDigest();

    VclCompilation compilation();

    /** The value at an inner boundary of the window, when its lower bound is already proven. */
    Optional<Evaluation> provePrefix(
        ScalarValue subject,
        String subjectDigest,
        IntervalWindowSchedule.Recipe recipe,
        ProofSearch proof
    );

    Optional<Evaluation> proveClosed(
        ScalarValue subject,
        String subjectDigest,
        IntervalWindowSchedule.Recipe recipe,
        ProofSearch proof
    );

    /** A keyed aggregate over covered journal rows. */
    record Aggregate(
        RuleJournalWindowBatch batch,
        Supplier<VclCompilation> compiled
    ) implements IntervalWindowEvaluator {
        @Override
        public String subjectDigest(ScalarValue subject) {
            return batch.aggregateSubjectDigest(subject);
        }

        @Override
        public void requireMeasurable(ScalarValue subject, IntervalWindowSchedule.Recipe recipe) {
            if (subject == null || (recipe.prefixIndex() > 0 && !batch.usesCountPrefixes())) {
                throw new VclException("WINDOW_LOWER_BOUND_UNAVAILABLE", "");
            }
        }

        @Override
        public String planDigest() {
            return batch.evaluatorPlanDigest();
        }

        @Override
        public VclCompilation compilation() {
            return compiled.get();
        }

        @Override
        public Optional<Evaluation> provePrefix(
            ScalarValue subject,
            String subjectDigest,
            IntervalWindowSchedule.Recipe recipe,
            ProofSearch proof
        ) {
            return covered(subject, recipe, recipe.measuredThrough(), proof);
        }

        @Override
        public Optional<Evaluation> proveClosed(
            ScalarValue subject,
            String subjectDigest,
            IntervalWindowSchedule.Recipe recipe,
            ProofSearch proof
        ) {
            return covered(subject, recipe, recipe.window().endExclusive(), proof);
        }

        private Optional<Evaluation> covered(
            ScalarValue subject,
            IntervalWindowSchedule.Recipe recipe,
            Instant through,
            ProofSearch proof
        ) {
            return batch
                .evaluateCovered(
                    subject,
                    recipe.window(),
                    through,
                    recipe.minimumCheckpoint(),
                    proof
                )
                .map(result ->
                    new Evaluation(
                        new IntervalFinalization(
                            new RuleCompilationSnapshot.WindowPreview(
                                result.inputDigest(),
                                result.value()
                            ),
                            result.proof(),
                            result.cut().digest(),
                            result.cut().head(),
                            result.through()
                        ),
                        (decided, value, complete) -> result.decision()
                    )
                );
        }
    }

    /** An interval union over the rows of the source alone. */
    record DirectUnion(
        RuleCompilationSnapshot snapshot,
        VclCompiler compiler,
        String node
    ) implements IntervalWindowEvaluator {
        @Override
        public String subjectDigest(ScalarValue subject) {
            return VclWindowSessionKernel.identity(subject);
        }

        @Override
        public void requireMeasurable(ScalarValue subject, IntervalWindowSchedule.Recipe recipe) {}

        @Override
        public String planDigest() {
            return snapshot.intervals().prepareIntervalUnion(compiler, node).digest();
        }

        @Override
        public VclCompilation compilation() {
            return snapshot.compile(compiler);
        }

        @Override
        public Optional<Evaluation> provePrefix(
            ScalarValue subject,
            String subjectDigest,
            IntervalWindowSchedule.Recipe recipe,
            ProofSearch proof
        ) {
            return snapshot
                .intervals()
                .proveDirectIntervalPrefix(
                    compiler,
                    node,
                    subjectDigest,
                    recipe.window(),
                    recipe.measuredThrough(),
                    recipe.minimumCheckpoint(),
                    proof
                )
                .map(this::decided);
        }

        @Override
        public Optional<Evaluation> proveClosed(
            ScalarValue subject,
            String subjectDigest,
            IntervalWindowSchedule.Recipe recipe,
            ProofSearch proof
        ) {
            return snapshot
                .intervals()
                .finalizeDirectIntervalUnion(
                    compiler,
                    node,
                    subjectDigest,
                    recipe.window(),
                    recipe.minimumCheckpoint(),
                    proof
                )
                .map(this::decided);
        }

        private Evaluation decided(IntervalFinalization finalization) {
            return new Evaluation(finalization, (subject, result, complete) ->
                decide(
                    snapshot.intervals().intervalDecision(compiler, node, subject),
                    result,
                    complete
                )
            );
        }
    }

    /** An interval union whose rows were joined with pinned reference datasets. */
    record ReferencedUnion(
        RulePreparedLookups lookups,
        String node
    ) implements IntervalWindowEvaluator {
        @Override
        public String subjectDigest(ScalarValue subject) {
            return VclWindowSessionKernel.identity(subject);
        }

        @Override
        public void requireMeasurable(ScalarValue subject, IntervalWindowSchedule.Recipe recipe) {}

        @Override
        public String planDigest() {
            return lookups.intervalPlanDigest(node);
        }

        @Override
        public VclCompilation compilation() {
            return lookups.compilation();
        }

        @Override
        public Optional<Evaluation> provePrefix(
            ScalarValue subject,
            String subjectDigest,
            IntervalWindowSchedule.Recipe recipe,
            ProofSearch proof
        ) {
            return lookups
                .proveIntervalPrefix(
                    node,
                    subjectDigest,
                    recipe.window(),
                    recipe.measuredThrough(),
                    lookups.referenceStartPins(),
                    recipe.minimumCheckpoint(),
                    proof
                )
                .map(this::decided);
        }

        @Override
        public Optional<Evaluation> proveClosed(
            ScalarValue subject,
            String subjectDigest,
            IntervalWindowSchedule.Recipe recipe,
            ProofSearch proof
        ) {
            return lookups
                .finalizeIntervalUnion(
                    node,
                    subjectDigest,
                    recipe.window(),
                    lookups.referenceStartPins(),
                    recipe.minimumCheckpoint(),
                    proof
                )
                .map(this::decided);
        }

        private Evaluation decided(IntervalFinalization finalization) {
            return new Evaluation(finalization, (subject, result, complete) ->
                decide(lookups.intervalDecision(node, subject), result, complete)
            );
        }
    }

    private static JsonNode decide(
        JournalWindowDecision decision,
        ScalarValue result,
        boolean complete
    ) {
        return complete ? decision.evaluate(result) : decision.evaluateLowerBound(result);
    }
}

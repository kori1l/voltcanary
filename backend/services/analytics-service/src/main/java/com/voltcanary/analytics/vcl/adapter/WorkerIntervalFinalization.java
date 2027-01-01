package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.VclTimingPlan;
import com.voltcanary.analytics.vcl.adapter.IntervalWindowEvaluator.Evaluation;
import com.voltcanary.analytics.vcl.adapter.IntervalWindowEvaluator.ProofSearch;
import com.voltcanary.analytics.vcl.adapter.RuleIntervalPreparation.IntervalFinalization;
import com.voltcanary.vcl.VclCompiler;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Finishes a due interval window: validate its schedule, prove it, measure, decide, commit. */
final class WorkerIntervalFinalization {

    private final WorkerRuleCompilationSnapshots ownerContext;

    WorkerIntervalFinalization(WorkerRuleCompilationSnapshots ownerContext) {
        this.ownerContext = ownerContext;
    }

    void finishIntervalWindow(
        RuleDeployment candidate,
        JdbcKeyedStateStore store,
        KeyedStateStore.DueTimer due,
        VclCompiler compiler,
        UUID holder
    ) {
        var window = DueIntervalWindow.open(ownerContext, candidate, store, due, compiler);
        var evaluation = prove(window);
        if (evaluation == null && !sourceIdle(window, store)) {
            return;
        }
        var outputs = IntervalWindowOutputs.of(window, store, evaluation);
        commit(
            window,
            store,
            holder,
            evaluation == null ? null : evaluation.finalization(),
            outputs
        );
    }

    private Evaluation prove(DueIntervalWindow window) {
        var recipe = window.recipe();
        String subjectDigest = window.due().key().subjectDigest();
        if (recipe.prefixIndex() > 0) {
            var prefix = window
                .evaluator()
                .provePrefix(
                    window.subject(),
                    subjectDigest,
                    recipe,
                    proofDueAt(window, window.due().scheduled().timer().dueAt())
                );
            if (prefix.isPresent()) {
                return prefix.get();
            }
        }
        return window
            .evaluator()
            .proveClosed(
                window.subject(),
                subjectDigest,
                recipe,
                proofDueAt(window, recipe.dueAt())
            )
            .orElse(null);
    }

    private ProofSearch proofDueAt(DueIntervalWindow window, Instant expectedDue) {
        return (from, until) -> {
            DueIntervalWindow.requireSchedule(until.equals(expectedDue));
            var active = window.active();
            var target = window.input().target();
            return ownerContext.captures.findCoverage(
                active.account(),
                active.epoch(),
                target.id(),
                target.revision(),
                window.recipe().generation(),
                from,
                until,
                window.recipe().minimumCheckpoint()
            );
        };
    }

    private static boolean sourceIdle(DueIntervalWindow window, JdbcKeyedStateStore store) {
        var timing = VclTimingPlan.compile(window.evaluator().compilation());
        return (
            !store.databaseTime().isBefore(window.recipe().dueAt()) &&
            WorkerRuleCompilationSnapshots.sourceIdle(store, window.input().start(), timing)
        );
    }

    /** The lease is taken first; authority and coverage are checked again under it. */
    private static void commit(
        DueIntervalWindow window,
        JdbcKeyedStateStore store,
        UUID holder,
        IntervalFinalization finalization,
        IntervalWindowOutputs outputs
    ) {
        var due = window.due();
        var scheduled = due.scheduled();
        var timer = scheduled.timer();
        var opened = window.recipe().window().startInclusive();
        var lease = store.acquire(due.key(), due.pinsDigest(), holder);
        DueIntervalWindow.requireSchedule(
            lease.timers().equals(List.of(scheduled)) &&
                lease.snapshot().state().equals(timer.payload())
        );
        window.snapshot().reauthorize();
        if (finalization != null) {
            WorkerRuleCompilationSnapshots.recheckCoverage(
                window.input().start(),
                finalization.proof(),
                "INTERVAL_COVERAGE_CHANGED"
            );
        }
        boolean complete = window.completedBy(finalization);
        var next = complete
            ? window.recipe()
            : window.recipe().next(outputs.alert() == null ? null : outputs.measure().id());
        var timers = complete
            ? List.<KeyedStateStore.Timer>of()
            : List.of(IntervalWindowSchedule.timer(due.pinsDigest(), next));
        var transition = new KeyedStateStore.Transition(
            timer.id(),
            scheduled.stateRevision(),
            timer.digest(),
            lease.snapshot().revision(),
            next.state(),
            timers,
            new KeyedStateStore.TimerInput(timer.id(), scheduled.stateRevision()),
            outputs.stored()
        );
        if (
            finalization != null &&
            window.evaluator() instanceof IntervalWindowEvaluator.Aggregate aggregate
        ) {
            var frontier = aggregate
                .batch()
                .coveredFrontier(
                    due.key(),
                    window.recipe().window(),
                    finalization.measuredThrough(),
                    finalization.proof(),
                    finalization.proof().eventTimeDigest()
                );
            store.commitCoveredAggregate(
                due.key(),
                lease,
                transition,
                opened,
                window.active(),
                frontier
            );
        } else {
            store.commitSession(due.key(), lease, transition, opened, window.active());
        }
    }
}

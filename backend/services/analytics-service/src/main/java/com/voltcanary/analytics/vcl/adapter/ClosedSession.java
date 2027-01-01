package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.DurableZoneSession;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.VclSessionAbsenceKernel;
import com.voltcanary.analytics.vcl.VclWindowPlan;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclObservationReadiness;
import java.time.Instant;

/** A closed session whose wait was found to match the saved state. */
record ClosedSession(
    RuleDeployment active,
    ReviewedInput input,
    KeyedStateStore.DueTimer due,
    KeyedStateStore.Snapshot saved,
    SessionAbsenceSchedule.Recipe recipe,
    VclWindowPlan.Window window,
    RuleCompilationSnapshot snapshot,
    VclSessionAbsenceKernel.Plan plan
) {
    private static final String WAIT_CHANGED = "SESSION_WAIT_CHANGED";

    static ClosedSession open(
        WorkerRuleCompilationSnapshots ownerContext,
        RuleDeployment candidate,
        JdbcKeyedStateStore store,
        KeyedStateStore.DueTimer due,
        VclCompiler compiler
    ) {
        var active = ownerContext.current(candidate);
        var input = ownerContext.reviewedInput(active);
        var key = due.key();
        var saved = store.inspect(key, due.pinsDigest());
        var recipe = SessionAbsenceSchedule.recipe(due, saved.state());
        requireWait(
            recipe.node().equals(input.nodes().absence()) &&
                saved.revision() == due.scheduled().stateRevision()
        );
        var window = SessionAbsenceSchedule.window(key, saved.state(), input.nodes().zone());
        requireWait(window != null);
        var snapshot = input.snapshot(input.start());
        var pin = input.nodes().zone() ? DurableZoneSession.geometryPin(key, saved.state()) : null;
        var geometry =
            pin == null
                ? null
                : ownerContext
                      .circles()
                      .read(active, pin.zone(), pin.revision(), snapshot.sessionScope());
        var plan = snapshot
            .sessions()
            .prepareSessionAbsence(
                compiler,
                recipe.node(),
                null,
                geometry,
                pin == null ? null : pin.zone()
            );
        requireWait(
            due
                .scheduled()
                .timer()
                .dueAt()
                .equals(plan.timing().windowCloseDueAt(window.endExclusive()))
        );
        return new ClosedSession(active, input, due, saved, recipe, window, snapshot, plan);
    }

    long trigger() {
        return VclObservationReadiness.checkpoint(recipe.trigger());
    }

    Instant replayStart() {
        var boundary = active.start().boundary();
        var resumed = active.resumeFrom();
        return plan.replayStart(
            window.startInclusive(),
            resumed != null && resumed.isAfter(boundary) ? resumed : boundary
        );
    }

    VclWindowPlan.Window requestedCoverage() {
        return recipe.through() != null && recipe.through().isAfter(window.endExclusive())
            ? new VclWindowPlan.Window(window.startInclusive(), recipe.through())
            : window;
    }

    static void requireWait(boolean valid) {
        if (!valid) {
            throw new VclException(WAIT_CHANGED, "");
        }
    }
}

package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.DurableZoneSession;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.VclTimingPlan;
import com.voltcanary.analytics.vcl.adapter.WorkerSessionReplay.Replay;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclObservationReadiness;
import com.voltcanary.vcl.VclSourceCoverage;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/** Ends an expired session and decides what was absent in a closed one. */
final class WorkerSessionFinalization {

    private final WorkerRuleCompilationSnapshots ownerContext;

    WorkerSessionFinalization(WorkerRuleCompilationSnapshots ownerContext) {
        this.ownerContext = ownerContext;
    }

    void timeoutSession(
        RuleDeployment candidate,
        JdbcKeyedStateStore store,
        KeyedStateStore.DueTimer due,
        VclCompiler compiler,
        UUID holder
    ) {
        var active = ownerContext.current(candidate);
        var input = ownerContext.reviewedInput(active);
        if (input.nodes().session() == null) throw new VclException(
            "SESSION_OPERATOR_REQUIRED",
            ""
        );
        var head = input.start().atCurrentHead();
        long initial = VclObservationReadiness.checkpoint(head.generationStartCheckpoint());
        if (
            !store.sessionTimeoutReady(
                active,
                due,
                head.inputGeneration(),
                initial,
                VclObservationReadiness.checkpoint(head.capturedHeadCheckpoint())
            )
        ) {
            throw new VclException("SESSION_INPUT_PENDING", "");
        }
        var snapshot = input.snapshot(input.start());
        if (input.nodes().zone()) {
            var pin = DurableZoneSession.geometryPin(due.key(), due.scheduled().timer().payload());
            snapshot
                .sessions()
                .prepareZoneSession(compiler, input.nodes().session())
                .durable(
                    store,
                    active,
                    due.key(),
                    pin.zone(),
                    pin.revision(),
                    ownerContext.circles(),
                    () -> ownerContext.current(active)
                )
                .timeout(due, holder);
            return;
        }
        var session = snapshot
            .sessions()
            .prepareWindowSession(compiler, input.nodes().session())
            .durable(store, active, due.key(), () -> ownerContext.current(active));
        session.timeout(due, holder);
    }

    void finishSessionAbsence(
        RuleDeployment candidate,
        JdbcKeyedStateStore store,
        KeyedStateStore.DueTimer due,
        VclCompiler compiler,
        UUID holder
    ) {
        var session = ClosedSession.open(ownerContext, candidate, store, due, compiler);
        var replay = new WorkerSessionReplay(ownerContext.captures, session).replay();
        if (
            replay.waiting() && !sourceIdle(store, session.input().start(), session.plan().timing())
        ) return;
        commit(session, store, holder, replay, SessionAbsenceOutputs.of(session, store, replay));
    }

    /** The lease is taken first; authority and coverage are checked again under it. */
    private static void commit(
        ClosedSession session,
        JdbcKeyedStateStore store,
        UUID holder,
        Replay replay,
        SessionAbsenceOutputs outputs
    ) {
        var due = session.due();
        var saved = session.saved();
        var timer = due.scheduled().timer();
        var lease = store.acquire(due.key(), due.pinsDigest(), holder);
        ClosedSession.requireWait(
            lease.snapshot().equals(saved) && lease.timers().equals(List.of(due.scheduled()))
        );
        session.snapshot().reauthorize();
        if (replay.coverageDigest() != null) recheckCoverage(
            session.input().start(),
            replay.coverage(),
            "SESSION_COVERAGE_CHANGED"
        );
        store.commitSession(
            due.key(),
            lease,
            new KeyedStateStore.Transition(
                timer.id(),
                saved.revision(),
                timer.digest(),
                saved.revision(),
                saved.state(),
                List.of(),
                new KeyedStateStore.TimerInput(timer.id(), saved.revision()),
                outputs.stored()
            ),
            session.recipe().openedAt(),
            session.active()
        );
    }

    static boolean sourceIdle(
        JdbcKeyedStateStore store,
        SourceCaptureSnapshot journal,
        VclTimingPlan timing
    ) {
        var head = journal.atCurrentHead();
        var last = head.lastRecordedAt();
        var now = store.databaseTime().truncatedTo(ChronoUnit.MICROS);
        return (
            !now.isBefore(last) &&
            timing.idleExpired(last, now) &&
            head.capturedHeadCheckpoint().equals(journal.atCurrentHead().capturedHeadCheckpoint())
        );
    }

    static void recheckCoverage(
        SourceCaptureSnapshot journal,
        VclSourceCoverage proof,
        String error
    ) {
        if (
            !proof.equals(
                journal.coverage(
                    proof.proofId(),
                    proof.evidence().from(),
                    proof.evidence().until(),
                    true
                )
            )
        ) {
            throw new VclException(error, "");
        }
    }
}

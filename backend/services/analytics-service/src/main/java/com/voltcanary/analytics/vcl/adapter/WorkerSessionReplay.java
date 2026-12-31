package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.DurableWindowSession;
import com.voltcanary.analytics.vcl.DurableZoneSession;
import com.voltcanary.analytics.vcl.VclSessionAbsenceKernel;
import com.voltcanary.analytics.vcl.VclWindowPlan;
import com.voltcanary.analytics.vcl.adapter.RuleSessionPreparation.SessionAbsenceInput;
import com.voltcanary.vcl.VclObservationReadiness;
import com.voltcanary.vcl.VclSourceCoverage;
import java.time.Instant;
import java.util.UUID;

/** Replays a closed session, reading more of the journal until its boundary is covered. */
final class WorkerSessionReplay {

    /** Every widening asks the source owner again, so a moving boundary ends in waiting. */
    private static final int MAX_WIDENINGS = 3;

    private final WorkerSourceCaptureSnapshots captures;
    private final ClosedSession session;
    private final Instant replayStart;
    private final VclSessionAbsenceKernel kernel = new VclSessionAbsenceKernel();

    WorkerSessionReplay(WorkerSourceCaptureSnapshots captures, ClosedSession session) {
        this.captures = captures;
        this.session = session;
        this.replayStart = session.replayStart();
    }

    /** The journal rows read so far and the answer on them; an open replay has to wait. */
    record Replay(
        SessionAbsenceInput facts,
        VclSessionAbsenceKernel.Result result,
        boolean waiting
    ) {
        Replay awaiting() {
            return new Replay(facts, result, true);
        }

        VclSourceCoverage coverage() {
            return waiting ? null : facts.proof();
        }

        String coverageDigest() {
            var coverage = coverage();
            return coverage != null && coverage.qualifiesEventTime()
                ? coverage.eventTimeDigest()
                : null;
        }
    }

    Replay replay() {
        var covered = session.requestedCoverage();
        var facts = readCovered(covered, session.trigger());
        var result = evaluate(facts);
        var replay = new Replay(facts, result, false);
        if (
            replayOpen(result) ||
            VclObservationReadiness.checkpoint(facts.cut().throughCheckpoint()) < session.trigger()
        ) {
            replay = replayAhead(covered);
        }
        if (!replay.waiting()) {
            replay = widen(covered, replay);
        }
        return replayOpen(replay.result()) ||
            "SESSION_COVERAGE_UNKNOWN".equals(replay.result().absence().reason())
            ? replay.awaiting()
            : replay;
    }

    /** Speculative replay identifies a boundary but cannot finalize a decision. */
    private Replay replayAhead(VclWindowPlan.Window covered) {
        var facts = session
            .snapshot()
            .sessions()
            .readSessionAbsenceInput(
                session.plan(),
                session.due().key(),
                session.plan().replayEnd(session.window().endExclusive()),
                replayStart,
                covered,
                session.recipe().checkpoint(),
                null,
                true
            );
        var result = evaluate(facts);
        return new Replay(facts, result, result.window() == null);
    }

    /**
     * Every retry widens the requested proof and must retain the journal observations already seen.
     */
    private Replay widen(VclWindowPlan.Window requested, Replay first) {
        var replay = first;
        var covered = requested;
        for (int widening = 0; needsWiderProof(replay, covered); widening++) {
            if (widening == MAX_WIDENINGS) {
                return replay.awaiting();
            }
            covered = union(covered, replay.result().window());
            long seen = Math.max(session.trigger(), replay.facts().lastRelevantCheckpoint());
            var facts = readCovered(covered, seen);
            if (
                facts.proof() == null ||
                !facts.proof().qualifiesEventTime() ||
                VclObservationReadiness.checkpoint(facts.cut().throughCheckpoint()) < seen
            ) {
                return replay.awaiting();
            }
            replay = new Replay(facts, evaluate(facts), false);
        }
        return replay;
    }

    private static boolean needsWiderProof(Replay replay, VclWindowPlan.Window covered) {
        var window = replay.result().window();
        return (
            window != null &&
            (replay.facts().proof() == null ||
                window.startInclusive().isBefore(covered.startInclusive()) ||
                window.endExclusive().isAfter(covered.endExclusive()))
        );
    }

    private static VclWindowPlan.Window union(
        VclWindowPlan.Window first,
        VclWindowPlan.Window second
    ) {
        return new VclWindowPlan.Window(
            second.startInclusive().isBefore(first.startInclusive())
                ? second.startInclusive()
                : first.startInclusive(),
            second.endExclusive().isAfter(first.endExclusive())
                ? second.endExclusive()
                : first.endExclusive()
        );
    }

    private SessionAbsenceInput readCovered(VclWindowPlan.Window covered, long minimumCheckpoint) {
        var active = session.active();
        var input = session.input();
        UUID proof = captures.findCoverage(
            active.account(),
            active.epoch(),
            input.target().id(),
            input.target().revision(),
            input.start().inputGeneration(),
            covered.startInclusive(),
            session.plan().timing().windowCloseDueAt(covered.endExclusive()),
            minimumCheckpoint
        );
        return session
            .snapshot()
            .sessions()
            .readSessionAbsenceInput(
                session.plan(),
                session.due().key(),
                covered.endExclusive(),
                replayStart,
                covered,
                session.recipe().checkpoint(),
                proof,
                false
            );
    }

    private VclSessionAbsenceKernel.Result evaluate(SessionAbsenceInput facts) {
        var plan = session.plan();
        var key = session.due().key();
        var state = session.saved().state();
        return session.input().nodes().zone()
            ? kernel.evaluate(
                  plan,
                  DurableZoneSession.sessionState(key, state),
                  facts.cut(),
                  facts.proof(),
                  plan.scope()
              )
            : kernel.evaluate(
                  plan,
                  DurableWindowSession.decode(key, state),
                  facts.cut(),
                  facts.proof(),
                  plan.scope()
              );
    }

    private static boolean replayOpen(VclSessionAbsenceKernel.Result result) {
        return "SESSION_REPLAY_OPEN".equals(result.absence().reason());
    }
}

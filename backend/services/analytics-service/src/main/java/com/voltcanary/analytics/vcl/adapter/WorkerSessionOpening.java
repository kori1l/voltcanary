package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.DurableZoneSession;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.adapter.WorkerObservationOpening.Observation;
import com.voltcanary.analytics.vcl.adapter.WorkerObservationOpening.Page;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Routes a journal row to the session it belongs to, or to every session it may belong to. */
@RequiredArgsConstructor
final class WorkerSessionOpening {

    private final WorkerRuleCompilationSnapshots ownerContext;
    private final JdbcKeyedStateStore store;
    private final UUID holder;

    void observe(Page page, Observation observation) {
        if (page.input().nodes().zone()) {
            observeZone(page, observation);
        } else {
            observeWindow(page, observation);
        }
        page.plans().snapshot().reauthorize();
    }

    private void observeZone(Page page, Observation observation) {
        var active = page.active();
        var nodes = page.input().nodes();
        var session = page.plans().zone();
        var routed = session.route(active.epoch(), observation.event());
        if (routed.isEmpty() && nodes.absence() != null) {
            session
                .unresolved(observation.event())
                .ifPresent(value -> reconsiderSessions(page, observation, value));
        }
        routed
            .filter(candidate -> active.includesSessionObservation(candidate.value().eventTime()))
            .ifPresent(candidate -> {
                var value = candidate.value();
                var pinned = store.zonePin(value.key());
                if (
                    pinned.isEmpty() &&
                    (page.draining() ||
                        !candidate.included() ||
                        value.position() == null ||
                        store.drainingOccurrence(active, value.key()))
                ) {
                    return;
                }
                UUID zone = pinned.map(DurableZoneSession.GeometryPin::zone).orElse(value.zone());
                if (zone != null) {
                    session
                        .durable(
                            store,
                            active,
                            value.key(),
                            zone,
                            pinned.map(DurableZoneSession.GeometryPin::revision).orElse(0L),
                            ownerContext.circles(),
                            () -> ownerContext.current(active),
                            nodes.absence(),
                            observation.checkpoint(),
                            value.eventTime()
                        )
                        .observe(
                            value,
                            holder,
                            (from, through) ->
                                session.replayHistory(
                                    active,
                                    value.key(),
                                    observation.checkpoint(),
                                    from,
                                    through
                                ),
                            candidate.included()
                        );
                }
            });
    }

    private void observeWindow(Page page, Observation observation) {
        var active = page.active();
        var nodes = page.input().nodes();
        var session = page.plans().session();
        var routed = session.route(active.epoch(), observation.event());
        if (routed.isEmpty() && nodes.absence() != null) {
            session
                .unresolved(observation.event())
                .ifPresent(value -> reconsiderSessions(page, observation, value));
        }
        routed
            .filter(
                value ->
                    active.includesSessionObservation(value.value().eventTime()) &&
                    (page.draining() || !value.included()
                        ? store.hasCommittedState(value.key())
                        : !store.drainingOccurrence(active, value.key()))
            )
            .ifPresent(value ->
                session
                    .durable(
                        store,
                        active,
                        value.key(),
                        () -> ownerContext.current(active),
                        nodes.absence(),
                        observation.checkpoint(),
                        value.value().eventTime()
                    )
                    .observe(
                        value.value(),
                        holder,
                        (from, through) ->
                            session.replayHistory(
                                active,
                                value.key(),
                                observation.checkpoint(),
                                from,
                                through
                            ),
                        value.included()
                    )
            );
    }

    /** An unreadable row may belong to any closed session around it, so those wait for it. */
    private void reconsiderSessions(
        Page page,
        Observation observation,
        RuleSessionPreparation.UnresolvedSessionInput unresolved
    ) {
        var active = page.active();
        var nodes = page.input().nodes();
        if (!active.includesSessionObservation(unresolved.at())) {
            return;
        }
        UUID event = WorkerRuleCompilationSnapshots.uuid(
            observation.event().path("inputEventId").textValue()
        );
        String digest = VclCanonical.sha256(
            "UNRESOLVED_SESSION_INPUT/1\n" + VclCanonical.encode(observation.event())
        );
        for (var candidate : store.sessionCandidates(active, unresolved)) {
            var key = candidate.key();
            var saved = store.inspect(key, candidate.pins());
            var window = SessionAbsenceSchedule.window(key, saved.state(), nodes.zone());
            if (
                window == null ||
                unresolved.at().isBefore(window.startInclusive()) ||
                unresolved.at().isAfter(window.endExclusive())
            ) {
                continue;
            }
            var prior = store.inputReceipt(
                key,
                candidate.pins(),
                KeyedStateStore.InputKind.OBSERVATION,
                event,
                1
            );
            if (prior.isPresent()) {
                if (!digest.equals(prior.get().inputDigest())) {
                    throw new VclException("KEY_INPUT_CONFLICT", "");
                }
                continue;
            }
            var lease = store.acquire(key, candidate.pins(), holder);
            if (!lease.snapshot().equals(saved)) {
                throw new VclException("SESSION_WAIT_CHANGED", "");
            }
            var unchanged = new KeyedStateStore.Transition(
                event,
                1,
                digest,
                saved.revision(),
                saved.state(),
                List.of(),
                null
            );
            var scheduled = SessionAbsenceSchedule.schedule(
                store,
                key,
                lease,
                unchanged,
                nodes.absence(),
                observation.checkpoint(),
                candidate.openedAt(),
                unresolved.at(),
                nodes.zone(),
                unresolved.timing()
            );
            if (
                scheduled
                    .timers()
                    .equals(
                        lease.timers().stream().map(KeyedStateStore.ScheduledTimer::timer).toList()
                    )
            ) {
                continue;
            }
            page.plans().snapshot().reauthorize();
            store.commitSession(key, lease, scheduled, candidate.openedAt(), active);
        }
    }
}

package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.RuleDeploymentState;
import com.voltcanary.analytics.vcl.VclSustainedPlan;
import com.voltcanary.analytics.vcl.VclTimingPlan;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclObservationReadiness;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Feeds the journal rows behind the opening checkpoint to the operator of a deployed rule. */
@RequiredArgsConstructor
final class WorkerObservationOpening {

    private static final int PAGE_SIZE = 8;

    private final WorkerRuleCompilationSnapshots ownerContext;
    private final JdbcKeyedStateStore store;
    private final VclCompiler compiler;
    private final UUID holder;

    record OpeningPlans(
        RuleCompilationSnapshot snapshot,
        RulePreparedLookups references,
        RuleZoneBatch zone,
        RuleSessionBatch session,
        VclSustainedPlan sustained,
        RuleJournalWindowBatch aggregate
    ) {}

    record Page(
        RuleDeployment active,
        ReviewedInput input,
        SourceCaptureSnapshot latest,
        OpeningPlans plans,
        boolean draining
    ) {}

    record Observation(JsonNode event, String checkpoint, long position) {
        static Observation of(JsonNode event) {
            String checkpoint = event.path("checkpoint").textValue();
            return new Observation(
                event,
                checkpoint,
                VclObservationReadiness.checkpoint(checkpoint)
            );
        }
    }

    void openPage(RuleDeployment candidate) {
        var active = ownerContext.current(candidate);
        if (active.start() == null) {
            return;
        }
        var input = ownerContext.reviewedInput(active);
        boolean draining = active.state() == RuleDeploymentState.DRAINING;
        if (draining && input.nodes().session() == null) {
            return;
        }
        var latest = input.start().atCurrentHead();
        UUID generation = latest.inputGeneration();
        long initial = VclObservationReadiness.checkpoint(latest.generationStartCheckpoint());
        long after = store.openingCheckpoint(active, generation, initial);
        long head = VclObservationReadiness.checkpoint(latest.capturedHeadCheckpoint());
        if (after > head) {
            throw new VclException("CAPTURE_CHECKPOINT_REGRESSED", "");
        }
        if (after == head) {
            return;
        }
        Long referenceRevision = input.references()
            ? store.referenceCorrectionRevision(active)
            : null;
        var rows = latest.readPage(Long.toString(after), PAGE_SIZE);
        var page = new Page(active, input, latest, plans(active, input), draining);
        for (var event : rows.observations()) {
            var observation = Observation.of(event);
            open(page, observation);
            if (
                !store.advanceOpeningCheckpoint(
                    active,
                    generation,
                    initial,
                    after,
                    observation.position(),
                    referenceRevision
                )
            ) {
                return;
            }
            after = observation.position();
        }
    }

    private OpeningPlans plans(RuleDeployment active, ReviewedInput input) {
        var nodes = input.nodes();
        var snapshot = input.snapshot(input.start());
        var references = input.references()
            ? ownerContext.windowReferences(active, compiler).lookups()
            : null;
        var zone = nodes.zone()
            ? snapshot.sessions().prepareZoneSession(compiler, nodes.session())
            : null;
        var session =
            nodes.session() != null && !nodes.zone()
                ? snapshot.sessions().prepareWindowSession(compiler, nodes.session())
                : null;
        var sustained =
            nodes.sustained() == null
                ? null
                : snapshot.sustained().prepareSustained(compiler, nodes.sustained());
        var aggregate =
            nodes.aggregate() == null
                ? null
                : references != null
                  ? references.journalAggregate(nodes.aggregate())
                  : snapshot
                        .windows()
                        .prepareJournalWindowBatch(
                            compiler,
                            nodes.aggregate(),
                            RuleJournalWindowBatch.MEMBERSHIP_BUDGET,
                            true
                        );
        return new OpeningPlans(snapshot, references, zone, session, sustained, aggregate);
    }

    private void open(Page page, Observation observation) {
        var nodes = page.input().nodes();
        if (nodes.session() != null) {
            new WorkerSessionOpening(ownerContext, store, holder).observe(page, observation);
        } else if (nodes.interval() != null) {
            stageIntervals(page, observation);
        } else if (nodes.sustained() != null) {
            observeSustained(page, observation);
        } else {
            stageAggregate(page, observation);
        }
        if (page.plans().references() != null) {
            stageCorrected(page, observation);
        }
    }

    private void stageIntervals(Page page, Observation observation) {
        var active = page.active();
        var nodes = page.input().nodes();
        var snapshot = page.plans().snapshot();
        var references = page.plans().references();
        if (references != null) {
            references.stageIntervalWindows(
                nodes.interval(),
                page.input().target(),
                active,
                store,
                observation.event(),
                holder
            );
        } else {
            snapshot
                .staging()
                .stageIntervalWindows(
                    compiler,
                    nodes.interval(),
                    page.input().target(),
                    active,
                    store,
                    observation.event(),
                    holder
                );
            snapshot.reauthorize();
        }
    }

    private void observeSustained(Page page, Observation observation) {
        var active = page.active();
        var nodes = page.input().nodes();
        var snapshot = page.plans().snapshot();
        snapshot
            .sustained()
            .observeSustained(
                page.plans().sustained(),
                nodes.sustained(),
                active,
                store,
                observation.event(),
                holder,
                () -> ownerContext.current(active)
            );
        snapshot.reauthorize();
    }

    private void stageAggregate(Page page, Observation observation) {
        var active = page.active();
        var snapshot = page.plans().snapshot();
        var batch = page.plans().aggregate();
        var route = batch.route(observation.event());
        var windows = route
            .windows()
            .stream()
            .filter(window -> active.includesWindow(window.startInclusive()))
            .toList();
        if (route.subject() == null) {
            var occurrences = windows.stream().map(IntervalWindowSchedule::occurrence).toList();
            for (var window : store.registeredWindows(active, occurrences)) {
                snapshot.reauthorize();
                IntervalWindowSchedule.stageCorrected(
                    store,
                    active,
                    window,
                    observation.position(),
                    holder
                );
            }
        } else {
            for (var window : windows) {
                batch.stageAggregateWindow(
                    store,
                    active,
                    route.subject(),
                    window,
                    observation.position(),
                    observation.event(),
                    holder
                );
            }
        }
        snapshot.reauthorize();
    }

    /** A late row also reopens the windows whose references were corrected. */
    private void stageCorrected(Page page, Observation observation) {
        var active = page.active();
        var nodes = page.input().nodes();
        var snapshot = page.plans().snapshot();
        var references = page.plans().references();
        var timing = VclTimingPlan.compile(references.compilation());
        var eventTime = Instant.parse(observation.event().path("eventTime").textValue());
        var recordedAt = Instant.parse(observation.event().path("recordedAt").textValue());
        if (timing.classify(eventTime, recordedAt) != VclTimingPlan.Admission.QUARANTINED_FUTURE) {
            var range = IntervalWindowStaging.correctionRange(
                observation.event(),
                page.latest(),
                page.input().target(),
                nodes.interval() != null
            );
            for (var corrected : store.correctedWindows(
                active,
                range.startInclusive(),
                range.endExclusive()
            )) {
                snapshot.reauthorize();
                IntervalWindowSchedule.stageCorrected(
                    store,
                    active,
                    corrected,
                    observation.position(),
                    holder
                );
            }
        }
    }
}

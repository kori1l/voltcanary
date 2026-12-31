package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.analytics.vcl.VclIntervalUnionKernel;
import com.voltcanary.analytics.vcl.VclIntervalUnionPlan;
import com.voltcanary.analytics.vcl.VclTimingPlan;
import com.voltcanary.analytics.vcl.VclWindowPlan;
import com.voltcanary.analytics.vcl.VclWindowSessionKernel;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclCompilation;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclObservationReadiness;
import com.voltcanary.vcl.VclSourceBindingProfile;
import com.voltcanary.vcl.VclWindowEmission;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Registers the interval windows that one reported observation overlaps. */
@RequiredArgsConstructor
final class IntervalWindowStaging {

    private final RuleCompilationSnapshot snapshot;

    void stageIntervalWindows(
        VclCompiler compiler,
        String nodeId,
        SourceBindingSnapshots.Target target,
        RuleDeployment deployment,
        JdbcKeyedStateStore store,
        JsonNode event,
        UUID holder
    ) {
        stageIntervalWindows(
            snapshot.compile(compiler),
            snapshot.metadata(),
            null,
            nodeId,
            target,
            deployment,
            store,
            event,
            holder
        );
    }

    void stageIntervalWindows(
        VclCompilation compilation,
        RuleOwnerMetadata owner,
        RulePreparedLookups prepared,
        String nodeId,
        SourceBindingSnapshots.Target target,
        RuleDeployment deployment,
        JdbcKeyedStateStore store,
        JsonNode event,
        UUID holder
    ) {
        var plan = VclIntervalUnionPlan.compile(compilation, nodeId, owner);
        var timing = VclTimingPlan.compile(compilation);
        var journal = snapshot.journals.get(target);
        if (journal == null || !deployment.account().equals(journal.accountId())) {
            throw new VclException("SOURCE_CAPTURE_UNAVAILABLE", "");
        }
        var definition = journal.binding(target.id(), target.revision()).orElseThrow().definition();
        var contract = com.voltcanary.vcl.VclSourceBindingProfile.intervalFields(
            definition
        ).orElseThrow(() -> new VclException("INTERVAL_REPORT_CONTRACT_REQUIRED", ""));
        UUID id = UUID.fromString(event.path("inputEventId").textValue());
        var eventTime = Instant.parse(event.path("eventTime").textValue());
        if (
            timing.classify(eventTime, Instant.parse(event.path("recordedAt").textValue())) ==
            VclTimingPlan.Admission.QUARANTINED_FUTURE
        ) return;
        var operator = RuleIntervalPreparation.intervalOperator(compilation, nodeId);
        var input = JournalInputRows.read(compilation, operator, prepared);
        int firstPrefix = VclWindowEmission.LOWER_BOUND_PROVEN.matches(
            operator.config().path("emit")
        )
            ? 1
            : 0;
        if (
            !target.id().toString().equals(input.source().config().path("bindingId").textValue()) ||
            target.revision() != input.source().config().path("schemaRevision").longValue()
        ) {
            throw new VclException("INTERVAL_SOURCE_COVERAGE_UNAVAILABLE", "");
        }
        var sample = RuleSustainedPreparation.sustainedSample(event, id, eventTime);
        requireIntervalReport(
            new VclIntervalUnionPlan.Row(id, sample.fields()),
            contract,
            eventTime
        );
        var rows = JournalInputRows.expand(
            prepared,
            input.steps(),
            sample,
            VclIntervalUnionKernel.MAX_INPUTS,
            new StringBuilder(),
            JournalInputRows.filters(compilation, input, owner, snapshot.decimalPolicy())
        );
        var generation = journal.inputGeneration();
        var route =
            prepared == null
                ? null
                : IntervalWindowSchedule.Route.from(target.id(), event, owner::reauthorizeInputs);
        var assigned = assign(
            rows,
            new WindowRecipes(nodeId, plan, timing, definition, contract, generation, firstPrefix),
            deployment
        );
        long checkpoint = VclObservationReadiness.checkpoint(event.path("checkpoint").textValue());
        for (var assignment : assigned.recipes().entrySet()) {
            owner.reauthorizeInputs();
            IntervalWindowSchedule.stage(
                store,
                deployment,
                assignment.getKey(),
                assignment.getValue(),
                checkpoint,
                holder,
                route
            );
        }
        for (var candidate : store.registeredWindows(
            deployment,
            List.copyOf(assigned.unresolved())
        )) {
            owner.reauthorizeInputs();
            IntervalWindowSchedule.stageCorrected(store, deployment, candidate, checkpoint, holder);
        }
    }

    /** What every window recipe of one operator and one journal has in common. */
    private record WindowRecipes(
        String nodeId,
        VclIntervalUnionPlan plan,
        VclTimingPlan timing,
        JsonNode definition,
        VclSourceBindingProfile.IntervalFields contract,
        UUID generation,
        int firstPrefix
    ) {
        IntervalWindowSchedule.Recipe recipe(VclWindowPlan.Window window, ScalarValue subject) {
            return new IntervalWindowSchedule.Recipe(
                nodeId,
                plan.digest(),
                generation,
                window,
                timing.windowCloseDueAt(plan.reportingHorizon(window, definition)),
                VclCanonical.encode(subject.literal()),
                firstPrefix,
                null,
                0,
                null
            );
        }
    }

    /** Windows of a row without a known subject concern every key that is already registered. */
    private record Assignments(
        Map<KeyedStateStore.Key, IntervalWindowSchedule.Recipe> recipes,
        Set<String> unresolved
    ) {}

    private static Assignments assign(
        List<VclIntervalUnionPlan.Row> rows,
        WindowRecipes recipes,
        RuleDeployment deployment
    ) {
        var assignments = new LinkedHashMap<KeyedStateStore.Key, IntervalWindowSchedule.Recipe>();
        var unresolvedWindows = new java.util.LinkedHashSet<String>();
        int memberships = 0;
        for (var row : rows) {
            var subjectValue = row.fields().get(recipes.plan().subjectField());
            var start = intervalBound(row, recipes.contract().start());
            var end = intervalBound(row, recipes.contract().end());
            if (subjectValue != null && subjectValue.isFailure()) throw new VclException(
                subjectValue.reason(),
                ""
            );
            boolean unresolved =
                subjectValue == null ||
                subjectValue.status() != ScalarValue.Status.OK ||
                subjectValue.isNull();
            if (start == null || end == null) throw new VclException(
                "INTERVAL_REPORT_BOUNDS_CHANGED",
                ""
            );
            for (var window : recipes.plan().overlappingWindows(start, end)) {
                if (!deployment.includesWindow(window.startInclusive())) continue;
                if (++memberships > VclIntervalUnionKernel.MAX_INPUTS) throw new VclException(
                    "WINDOW_FANOUT_LIMIT",
                    ""
                );
                if (unresolved) {
                    unresolvedWindows.add(IntervalWindowSchedule.occurrence(window));
                    continue;
                }
                String subject = VclWindowSessionKernel.identity(subjectValue);
                var key = new KeyedStateStore.Key(
                    deployment.account(),
                    deployment.rule(),
                    deployment.epoch(),
                    subject,
                    IntervalWindowSchedule.occurrence(window)
                );
                assignments.putIfAbsent(key, recipes.recipe(window, subjectValue));
            }
        }
        return new Assignments(assignments, unresolvedWindows);
    }

    static VclWindowPlan.Window correctionRange(
        JsonNode event,
        SourceCaptureSnapshot journal,
        SourceBindingSnapshots.Target target,
        boolean interval
    ) {
        var at = Instant.parse(event.path("eventTime").textValue());
        if (!interval) return new VclWindowPlan.Window(
            at,
            at.plus(1, java.time.temporal.ChronoUnit.MICROS)
        );
        var definition = journal
            .binding(target.id(), target.revision())
            .orElseThrow(() -> new VclException("SOURCE_CAPTURE_UNAVAILABLE", ""))
            .definition();
        var contract = com.voltcanary.vcl.VclSourceBindingProfile.intervalFields(
            definition
        ).orElseThrow(() -> new VclException("INTERVAL_REPORT_CONTRACT_REQUIRED", ""));
        UUID id = UUID.fromString(event.path("inputEventId").textValue());
        var row = new VclIntervalUnionPlan.Row(id, ObservationFields.all(event, id));
        return requireIntervalReport(row, contract, at);
    }

    private static Instant intervalBound(VclIntervalUnionPlan.Row row, UUID field) {
        var value = row.fields().get(field);
        return value == null || value.status() != ScalarValue.Status.OK || value.isNull()
            ? null
            : Instant.parse(value.literal().path("value").textValue());
    }

    private static VclWindowPlan.Window requireIntervalReport(
        VclIntervalUnionPlan.Row row,
        com.voltcanary.vcl.VclSourceBindingProfile.IntervalFields contract,
        Instant eventTime
    ) {
        var start = intervalBound(row, contract.start());
        var end = intervalBound(row, contract.end());
        if (
            start == null ||
            end == null ||
            !start.isBefore(end) ||
            !end.equals(eventTime) ||
            java.time.Duration.between(start, end).compareTo(
                java.time.Duration.of(contract.maxSpanUs(), java.time.temporal.ChronoUnit.MICROS)
            ) > 0
        ) {
            throw new VclException("INTERVAL_REPORT_BOUNDS_CHANGED", "");
        }
        return new VclWindowPlan.Window(start, end);
    }
}

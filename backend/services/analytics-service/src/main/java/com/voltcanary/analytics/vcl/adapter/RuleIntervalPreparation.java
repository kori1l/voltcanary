package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.analytics.vcl.VclIntervalUnionKernel;
import com.voltcanary.analytics.vcl.VclIntervalUnionPlan;
import com.voltcanary.analytics.vcl.VclTimingPlan;
import com.voltcanary.analytics.vcl.VclWindowPlan;
import com.voltcanary.analytics.vcl.adapter.RuleCompilationSnapshot.WindowPreview;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclCompilation;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclCoverageSearch;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclGraphMethod;
import com.voltcanary.vcl.VclMetadata;
import com.voltcanary.vcl.VclObservationPage;
import com.voltcanary.vcl.VclObservationReadiness;
import com.voltcanary.vcl.VclSourceCoverage;
import com.voltcanary.vcl.VclWindowEmission;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;

final class RuleIntervalPreparation {

    record IntervalFinalization(
        WindowPreview result,
        VclSourceCoverage proof,
        String cutDigest,
        String checkpoint,
        Instant measuredThrough
    ) {}

    private static final int REQUIRED_PROFILE_METHODS = 4;
    private static final int JOURNAL_READ_PAGE_SIZE = 128;

    private final RuleCompilationSnapshot snapshot;

    RuleIntervalPreparation(RuleCompilationSnapshot snapshot) {
        this.snapshot = snapshot;
    }

    VclIntervalUnionPlan prepareIntervalUnion(VclCompiler compiler, String nodeId) {
        return VclIntervalUnionPlan.compile(
            snapshot.compile(compiler),
            nodeId,
            snapshot.metadata()
        );
    }

    WindowPreview previewDirectIntervalUnion(
        VclCompiler compiler,
        String nodeId,
        String subjectDigest,
        VclWindowPlan.Window window,
        long byteBudget
    ) {
        return previewJournalIntervalUnion(
            snapshot.compile(compiler),
            snapshot.metadata(),
            null,
            nodeId,
            subjectDigest,
            window,
            byteBudget,
            null,
            null,
            window.endExclusive()
        );
    }

    String sourceCutDigest() {
        if (snapshot.journals.size() != 1) {
            throw new VclException("WINDOW_DIRECT_JOURNAL_REQUIRED", "");
        }
        return snapshot.journals.values().iterator().next().cutDigest();
    }

    JournalWindowDecision intervalDecision(
        VclCompiler compiler,
        String nodeId,
        ScalarValue subject
    ) {
        var compilation = snapshot.compile(compiler);
        return JournalWindowDecision.compileTyped(
            compilation,
            intervalOperator(compilation, nodeId),
            snapshot.decimalPolicy(),
            snapshot.metadata(),
            subject
        );
    }

    String intervalEvaluatorPlanDigest(VclCompiler compiler, String nodeId, String bundleDigest) {
        return intervalEvaluatorPlanDigest(
            snapshot.compile(compiler),
            snapshot.metadata(),
            null,
            nodeId,
            bundleDigest
        );
    }

    String intervalEvaluatorPlanDigest(
        VclCompilation compilation,
        RuleOwnerMetadata owner,
        RulePreparedLookups prepared,
        String nodeId,
        String bundleDigest
    ) {
        var operator = intervalOperator(compilation, nodeId);
        var input = JournalInputRows.read(compilation, operator, prepared);
        var methods = compilation
            .graph()
            .stream()
            .map(VclCompilation.Node::method)
            .filter(
                method ->
                    !Set.of(VclGraphMethod.LOOKUP_ASOF, VclGraphMethod.FILTER).contains(method)
            )
            .toList();
        if (
            methods.size() != REQUIRED_PROFILE_METHODS ||
            !Set.copyOf(methods).equals(
                Set.of(
                    VclGraphMethod.READ_STREAM,
                    VclGraphMethod.INTERVAL_UNION_WINDOW,
                    VclGraphMethod.COMPARE,
                    VclGraphMethod.EMIT_ALERT
                )
            ) ||
            compilation.graph().size() != methods.size() + input.steps().size() ||
            VclWindowEmission.recognized(operator.config().path("emit")).isEmpty()
        ) {
            throw new VclException("EVALUATOR_PROFILE_UNAVAILABLE", "");
        }
        var decision = JournalWindowDecision.compileShape(
            compilation,
            operator,
            snapshot.decimalPolicy(),
            owner
        );
        JournalInputRows.filters(compilation, input, owner, snapshot.decimalPolicy());
        snapshot
            .sessions()
            .sessionAlertIntent(decision.nodeId(), bundleDigest)
            .orElseThrow(() -> new VclException("EVALUATOR_PROFILE_UNAVAILABLE", ""));
        var plan = VclIntervalUnionPlan.compile(compilation, nodeId, owner);
        var timing = VclTimingPlan.compile(compilation);
        var sources = timing
            .requiredInputs()
            .stream()
            .filter(dependency -> dependency.kind() == VclMetadata.Resource.BINDING)
            .toList();
        if (sources.size() != 1) {
            throw new VclException("INTERVAL_SOURCE_COVERAGE_UNAVAILABLE", "");
        }
        var source = sources.getFirst();
        var journal = snapshot.journals.get(
            new SourceBindingSnapshots.Target(source.id(), source.revision())
        );
        if (source.kind() != VclMetadata.Resource.BINDING || journal == null) {
            throw new VclException("INTERVAL_SOURCE_COVERAGE_UNAVAILABLE", "");
        }
        var schema = journal.binding(source.id(), source.revision()).orElseThrow().definition();
        var latest = timing.windowCloseDueAt(
            Instant.EPOCH.plus(plan.maximumReportingRangeUs(schema), ChronoUnit.MICROS)
        );
        if (latest.isAfter(Instant.EPOCH.plus(VclCoverageSearch.MAX_INTERVAL))) {
            throw new VclException("INTERVAL_COVERAGE_RANGE_LIMIT", "");
        }
        owner.reauthorizeInputs();
        return VclCanonical.sha256(
            String.join(
                "\n",
                "DIRECT_JOURNAL_INTERVAL_EVALUATOR/1",
                plan.digest(),
                timing.digest(),
                decision.digest(),
                journal.cutDigest()
            )
        );
    }

    static VclCompilation.Node intervalOperator(VclCompilation compilation, String nodeId) {
        return compilation
            .graph()
            .stream()
            .filter(
                node ->
                    node.id().equals(nodeId) &&
                    node.method() == VclGraphMethod.INTERVAL_UNION_WINDOW
            )
            .findFirst()
            .orElseThrow(() -> new VclException("INTERVAL_OPERATOR_REQUIRED", ""));
    }

    Optional<IntervalFinalization> finalizeDirectIntervalUnion(
        VclCompiler compiler,
        String nodeId,
        String subjectDigest,
        VclWindowPlan.Window window,
        long minimumCheckpoint,
        BiFunction<Instant, Instant, UUID> discoverProof
    ) {
        return finalizeJournalIntervalUnion(
            snapshot.compile(compiler),
            snapshot.metadata(),
            null,
            nodeId,
            subjectDigest,
            window,
            window.endExclusive(),
            minimumCheckpoint,
            discoverProof
        );
    }

    Optional<IntervalFinalization> proveDirectIntervalPrefix(
        VclCompiler compiler,
        String nodeId,
        String subjectDigest,
        VclWindowPlan.Window window,
        Instant through,
        long minimumCheckpoint,
        BiFunction<Instant, Instant, UUID> discoverProof
    ) {
        var compilation = snapshot.compile(compiler);
        requireIntervalLowerBound(compilation, nodeId, window, through);
        return finalizeJournalIntervalUnion(
            compilation,
            snapshot.metadata(),
            null,
            nodeId,
            subjectDigest,
            window,
            through,
            minimumCheckpoint,
            discoverProof
        );
    }

    static void requireIntervalLowerBound(
        VclCompilation compilation,
        String nodeId,
        VclWindowPlan.Window window,
        Instant through
    ) {
        if (
            !VclWindowEmission.LOWER_BOUND_PROVEN.matches(
                intervalOperator(compilation, nodeId).config().path("emit")
            ) ||
            !through.isAfter(window.startInclusive()) ||
            !through.isBefore(window.endExclusive())
        ) {
            throw new VclException("INTERVAL_LOWER_BOUND_UNAVAILABLE", "");
        }
    }

    Optional<IntervalFinalization> finalizeJournalIntervalUnion(
        VclCompilation compilation,
        RuleOwnerMetadata owner,
        RulePreparedLookups prepared,
        String nodeId,
        String subjectDigest,
        VclWindowPlan.Window window,
        Instant measuredThrough,
        long minimumCheckpoint,
        BiFunction<Instant, Instant, UUID> discoverProof
    ) {
        var plan = VclIntervalUnionPlan.compile(compilation, nodeId, owner);
        var timing = VclTimingPlan.compile(compilation);
        var sources = timing
            .requiredInputs()
            .stream()
            .filter(input -> input.kind() == VclMetadata.Resource.BINDING)
            .toList();
        if (sources.size() != 1 || (prepared == null && timing.requiredInputs().size() != 1)) {
            throw new VclException("INTERVAL_SOURCE_COVERAGE_UNAVAILABLE", "");
        }
        var source = sources.getFirst();
        var journal = snapshot.journals.get(
            new SourceBindingSnapshots.Target(source.id(), source.revision())
        );
        if (journal == null) {
            throw new VclException("SOURCE_CAPTURE_UNAVAILABLE", "");
        }
        if (
            minimumCheckpoint > VclObservationReadiness.checkpoint(journal.capturedHeadCheckpoint())
        ) {
            journal = journal.atCheckpoint(Long.toString(minimumCheckpoint));
        }
        var definition = journal.binding(source.id(), source.revision()).orElseThrow().definition();
        var horizon = plan.reportingHorizon(window, measuredThrough, definition);
        var from = window.startInclusive();
        var due = timing.windowCloseDueAt(horizon);
        if (Duration.between(from, due).compareTo(VclCoverageSearch.MAX_INTERVAL) > 0) {
            throw new VclException("INTERVAL_COVERAGE_RANGE_LIMIT", "");
        }
        UUID proofId = discoverProof.apply(from, due);
        if (proofId == null) {
            return Optional.empty();
        }
        var proof = journal.coverage(proofId, from, due, true);
        if (!proof.qualifiesEventTime()) {
            return Optional.empty();
        }
        // The sealed reference manifests are a separate gate, not source event-time progress.
        if (
            proof.evidence().until().isBefore(due) ||
            timing.classify(proof.evidence().until(), proof.acceptedAt()) ==
                VclTimingPlan.Admission.QUARANTINED_FUTURE
        ) {
            return Optional.empty();
        }
        var covered = journal.forFinalization(proof);
        var result = previewJournalIntervalUnion(
            compilation,
            owner,
            prepared,
            nodeId,
            subjectDigest,
            window,
            RuleCompilationSnapshot.MAX_RETAINED_WINDOW_BYTES,
            covered,
            horizon,
            measuredThrough
        );
        if (!proof.equals(covered.coverage(proofId, from, due))) {
            throw new VclException("INTERVAL_COVERAGE_CHANGED", "");
        }
        if (prepared != null) {
            prepared.verifyManifests();
        }
        owner.reauthorizeInputs();
        return Optional.of(
            new IntervalFinalization(
                result,
                proof,
                covered.cutDigest(),
                covered.capturedHeadCheckpoint(),
                measuredThrough
            )
        );
    }

    WindowPreview previewJournalIntervalUnion(
        VclCompilation compilation,
        RuleOwnerMetadata owner,
        RulePreparedLookups prepared,
        String nodeId,
        String subjectDigest,
        VclWindowPlan.Window window,
        long byteBudget,
        SourceCaptureSnapshot covered,
        Instant reportingHorizon,
        Instant measuredThrough
    ) {
        if (byteBudget <= 0 || byteBudget > RuleCompilationSnapshot.MAX_RETAINED_WINDOW_BYTES) {
            throw new VclException("WINDOW_INPUT_BYTE_BUDGET_INVALID", "");
        }
        var input = JournalInputRows.read(
            compilation,
            intervalOperator(compilation, nodeId),
            prepared
        );
        var filters = JournalInputRows.filters(compilation, input, owner, snapshot.decimalPolicy());
        var source = input.source();
        var journal = snapshot.journals.get(
            new SourceBindingSnapshots.Target(
                UUID.fromString(source.config().path("bindingId").textValue()),
                source.config().path("schemaRevision").longValue()
            )
        );
        if (journal == null) {
            throw new VclException("SOURCE_CAPTURE_UNAVAILABLE", "");
        }
        if (covered != null) {
            journal = covered;
        }
        var plan = VclIntervalUnionPlan.compile(compilation, nodeId, owner);
        var horizon = reportingHorizon;
        if (horizon == null) {
            var definition = journal
                .binding(
                    UUID.fromString(source.config().path("bindingId").textValue()),
                    source.config().path("schemaRevision").longValue()
                )
                .orElseThrow()
                .definition();
            horizon = plan.reportingHorizon(window, measuredThrough, definition);
        }
        var timing = VclTimingPlan.compile(compilation);
        var fingerprints = new StringBuilder(
            String.join(
                "\n",
                "RULE_INTERVAL_UNION_JOURNAL/1",
                journal.cutDigest(),
                plan.digest(),
                subjectDigest,
                window.startInclusive().toString(),
                window.endExclusive().toString()
            )
        );
        if (!measuredThrough.equals(window.endExclusive())) {
            fingerprints.append("\nprefix\n").append(measuredThrough);
        }
        var rows = new ArrayList<VclIntervalUnionPlan.Row>();
        UUID future = null;
        // A report can arrive after the measured window and still overlap it.
        String after = journal.generationStartCheckpoint();
        VclObservationPage page;
        do {
            page = journal.readPage(
                after,
                JOURNAL_READ_PAGE_SIZE,
                window.startInclusive(),
                horizon
            );
            byteBudget -= page.bytes().length;
            if (byteBudget < 0) {
                throw new VclException("WINDOW_INPUT_BYTE_BUDGET_EXCEEDED", "");
            }
            for (var event : page.observations()) {
                var id = UUID.fromString(event.path("inputEventId").textValue());
                if (rows.size() >= VclIntervalUnionKernel.MAX_INPUTS) {
                    throw new VclException("INTERVAL_INPUT_LIMIT", "");
                }
                var sample = RuleSustainedPreparation.sustainedSample(
                    event,
                    id,
                    Instant.parse(event.path("eventTime").textValue())
                );
                if (
                    future == null &&
                    timing.classify(sample.at(), sample.recordedAt()) ==
                        VclTimingPlan.Admission.QUARANTINED_FUTURE
                ) {
                    future = id;
                }
                fingerprints.append('\n').append(VclCanonical.sha256(VclCanonical.encode(event)));
                rows.addAll(
                    JournalInputRows.expand(
                        prepared,
                        input.steps(),
                        sample,
                        VclIntervalUnionKernel.MAX_INPUTS - rows.size(),
                        fingerprints,
                        filters
                    )
                );
            }
            after = page.nextCheckpoint();
        } while (page.hasMore());
        var result = plan.evaluatePrefix(
            subjectDigest,
            window,
            measuredThrough,
            rows,
            owner.accessScopeDigest()
        );
        if (future != null && !result.isFailure()) {
            result = ScalarValue.unknown("INTERVAL_FUTURE_OBSERVATION", List.of(future));
        }
        owner.reauthorizeInputs();
        return new WindowPreview(VclCanonical.sha256(fingerprints.toString()), result);
    }
}

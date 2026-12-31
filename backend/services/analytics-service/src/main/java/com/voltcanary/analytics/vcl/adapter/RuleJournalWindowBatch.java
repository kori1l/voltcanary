package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.RuleStartCheckpoint;
import com.voltcanary.analytics.vcl.ScalarDecimalPolicy;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.analytics.vcl.VclIntervalUnionPlan;
import com.voltcanary.analytics.vcl.VclTimingPlan;
import com.voltcanary.analytics.vcl.VclWindowAggregateKernel;
import com.voltcanary.analytics.vcl.VclWindowPlan;
import com.voltcanary.analytics.vcl.VclWindowSessionKernel;
import com.voltcanary.analytics.vcl.adapter.RuleCompilationSnapshot.RetainedWindowInput;
import com.voltcanary.analytics.vcl.adapter.RuleCompilationSnapshot.WindowPreview;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclCompilation;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclMetadata;
import com.voltcanary.vcl.VclObservationPage;
import com.voltcanary.vcl.VclObservationReadiness;
import com.voltcanary.vcl.VclReducer;
import com.voltcanary.vcl.VclSourceCoverage;
import com.voltcanary.vcl.VclType;
import com.voltcanary.vcl.VclWindowEmission;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class RuleJournalWindowBatch {

    /** Rows times windows that one batch of a deployed rule may assign. */
    static final long MEMBERSHIP_BUDGET = 64L * VclWindowAggregateKernel.MAX_INPUTS;

    private static final String OCCURRENCE_DEDUP = "RULE_SUBJECT_OCCURRENCE";

    final RuleCompilationSnapshot snapshot;
    final VclWindowAggregateKernel.Plan plan;
    final long maximumMemberships;
    final SourceCaptureSnapshot journal;
    final VclTimingPlan timing;
    final String subjectField;
    final String valueField;
    final VclCompilation compilation;
    final VclCompilation.Node aggregateNode;
    final ScalarDecimalPolicy decimalPolicy;
    final JournalInputRows.Input input;
    final Map<String, java.util.function.Function<VclIntervalUnionPlan.Row, ScalarValue>> filters;
    final RulePreparedLookups prepared;
    final RuleOwnerMetadata owner;
    final JournalWindowReduction reduction;

    RuleJournalWindowBatch(
        RuleCompilationSnapshot snapshot,
        VclCompilation compilation,
        RulePreparedLookups prepared,
        VclCompilation.Node aggregateNode,
        JournalInputRows.Input input,
        SourceCaptureSnapshot journal,
        VclWindowAggregateKernel.Plan plan,
        long maximumMemberships
    ) {
        this.snapshot = snapshot;
        this.compilation = compilation;
        this.prepared = prepared;
        this.aggregateNode = aggregateNode;
        this.input = input;
        this.journal = journal;
        this.plan = plan;
        this.maximumMemberships = maximumMemberships;
        timing = VclTimingPlan.compile(compilation);
        decimalPolicy = snapshot.decimalPolicy();
        owner = prepared == null ? snapshot.metadata() : prepared.metadata();
        subjectField = aggregateNode.config().path("subjectFieldId").textValue();
        valueField = aggregateNode.config().path("valueFieldId").textValue();
        filters = JournalInputRows.filters(compilation, input, owner, decimalPolicy);
        reduction = new JournalWindowReduction(this);
    }

    public VclWindowAggregateKernel.Plan plan() {
        return plan;
    }

    public long maximumMemberships() {
        return maximumMemberships;
    }

    record AggregateRoute(ScalarValue subject, List<VclWindowPlan.Window> windows) {}

    AggregateRoute route(JsonNode observation) {
        var eventTime = Instant.parse(observation.path("eventTime").textValue());
        var recordedAt = Instant.parse(observation.path("recordedAt").textValue());
        if (timing.classify(eventTime, recordedAt) == VclTimingPlan.Admission.QUARANTINED_FUTURE) {
            return new AggregateRoute(null, List.of());
        }
        ScalarValue subject;
        if (prepared != null) {
            UUID id = UUID.fromString(observation.path("inputEventId").textValue());
            var rows = JournalInputRows.expand(
                prepared,
                input.steps(),
                RuleSustainedPreparation.sustainedSample(observation, id, eventTime),
                1,
                new StringBuilder(),
                filters
            );
            if (rows.isEmpty()) return new AggregateRoute(null, List.of());
            subject = rows.getFirst().fields().get(UUID.fromString(subjectField));
        } else {
            var identity = ObservationFields.field(observation, subjectField);
            if (!filters.isEmpty() && filterWindowObservation(observation, eventTime).isEmpty()) {
                return new AggregateRoute(null, List.of());
            }
            subject = ObservationFields.value(
                identity,
                UUID.fromString(observation.path("inputEventId").textValue())
            );
        }
        if (subject != null && subject.isFailure()) throw new VclException(subject.reason(), "");
        var windows = plan.windows().assign(eventTime).stream().distinct().toList();
        return new AggregateRoute(
            subject == null || subject.status() != ScalarValue.Status.OK || subject.isNull()
                ? null
                : subject,
            windows
        );
    }

    private List<VclIntervalUnionPlan.Row> filterWindowObservation(
        JsonNode observation,
        Instant eventTime
    ) {
        UUID id = UUID.fromString(observation.path("inputEventId").textValue());
        return JournalInputRows.expand(
            null,
            input.steps(),
            RuleSustainedPreparation.sustainedSample(observation, id, eventTime),
            1,
            new StringBuilder(),
            filters
        );
    }

    String evaluatorPlanDigest() {
        Instant end = Instant.EPOCH.plus(
            plan.windows().maximumSpanUs(),
            java.time.temporal.ChronoUnit.MICROS
        );
        if (
            timing
                .windowCloseDueAt(end)
                .isAfter(Instant.EPOCH.plus(com.voltcanary.vcl.VclCoverageSearch.MAX_INTERVAL))
        ) {
            throw new VclException("WINDOW_COVERAGE_PROFILE_UNAVAILABLE", "");
        }
        var decision = JournalWindowDecision.compileShape(
            compilation,
            aggregateNode,
            decimalPolicy,
            owner
        );
        requireOccurrenceDedup(decision);
        return VclCanonical.sha256(
            String.join(
                "\n",
                "DIRECT_JOURNAL_WINDOW_EVALUATOR/1",
                plan.digest(),
                timing.digest(),
                decision.digest()
            )
        );
    }

    public DurableJournalWindow durable(
        com.voltcanary.analytics.vcl.KeyedStateStore store,
        UUID executionEpoch,
        String subject,
        VclWindowPlan.Window window,
        UUID coverageProof
    ) {
        JournalWindowSource.Commit commit =
            store instanceof JdbcKeyedStateStore jdbc
                ? (key, lease, transition, watermark) ->
                      jdbc.commitJournalWindow(
                          key,
                          lease,
                          transition,
                          window.startInclusive(),
                          null,
                          watermark
                      )
                : (key, lease, transition, watermark) -> store.commit(key, lease, transition);
        return durable(
            store,
            executionEpoch,
            subject,
            window,
            coverageProof,
            () -> {},
            commit,
            null
        );
    }

    DurableJournalWindow durable(
        com.voltcanary.analytics.vcl.KeyedStateStore store,
        UUID executionEpoch,
        String subject,
        VclWindowPlan.Window window,
        UUID coverageProof,
        Runnable deploymentCheck,
        JournalWindowSource.Commit commit,
        String reviewedBundleDigest
    ) {
        return durable(
            store,
            executionEpoch,
            subject,
            window,
            coverageProof,
            deploymentCheck,
            commit,
            reviewedBundleDigest,
            () -> null
        );
    }

    Instant closeDueAt(VclWindowPlan.Window window) {
        return timing.windowCloseDueAt(window.endExclusive());
    }

    record CoveredAggregate(
        Instant through,
        RuleStartCheckpoint.JournalCut cut,
        String inputDigest,
        VclSourceCoverage proof,
        ScalarValue value,
        JsonNode decision
    ) {}

    boolean usesCountPrefixes() {
        var config = aggregateNode.config();
        return (
            VclReducer.COUNT.matches(config.path("reducer")) &&
            VclWindowEmission.LOWER_BOUND_PROVEN.matches(config.path("emit"))
        );
    }

    void stageAggregateWindow(
        JdbcKeyedStateStore store,
        RuleDeployment deployment,
        ScalarValue scalar,
        VclWindowPlan.Window window,
        long checkpoint,
        JsonNode event,
        UUID holder
    ) {
        var key = new KeyedStateStore.Key(
            deployment.account(),
            deployment.rule(),
            deployment.epoch(),
            aggregateSubjectDigest(scalar),
            IntervalWindowSchedule.occurrence(window)
        );
        var recipe = new IntervalWindowSchedule.Recipe(
            aggregateNode.id(),
            evaluatorPlanDigest(),
            journal.inputGeneration(),
            window,
            closeDueAt(window),
            VclCanonical.encode(scalar.literal()),
            usesCountPrefixes() &&
                java.time.temporal.ChronoUnit.MICROS.between(
                    window.startInclusive(),
                    window.endExclusive()
                ) >= 16
                ? 1
                : 0,
            null,
            0,
            null
        );
        owner.reauthorizeInputs();
        var route =
            prepared == null
                ? null
                : IntervalWindowSchedule.Route.from(
                      UUID.fromString(input.source().config().path("bindingId").textValue()),
                      event,
                      owner::reauthorizeInputs
                  );
        IntervalWindowSchedule.stage(store, deployment, key, recipe, checkpoint, holder, route);
    }

    String aggregateSubjectDigest(ScalarValue subject) {
        return usesCountPrefixes() || !ScalarValue.hasType(subject.literal(), VclType.Kind.TEXT)
            ? VclWindowSessionKernel.identity(subject)
            : VclCanonical.sha256(subject.literal().path("value").textValue());
    }

    JdbcJournalWatermarks.Candidate coveredFrontier(
        KeyedStateStore.Key key,
        VclWindowPlan.Window window,
        Instant through,
        VclSourceCoverage proof,
        String evidenceDigest
    ) {
        var dependency = timing
            .requiredInputs()
            .stream()
            .filter(dep -> dep.kind() == VclMetadata.Resource.BINDING)
            .findFirst()
            .orElseThrow(() -> new VclException("WINDOW_FRONTIER_PENDING", ""));
        var evidence = proof.evidence();
        var frontierAt = through;
        if (prepared == null) {
            var frontier = timing.watermark(
                List.of(
                    new VclTimingPlan.Progress(dependency, evidence.until(), proof.acceptedAt())
                ),
                timing.digest(),
                compilation.accessScopeDigest()
            );
            if (frontier.status() != ScalarValue.Status.OK) throw new VclException(
                "WINDOW_FRONTIER_PENDING",
                ""
            );
            frontierAt = Instant.parse(frontier.literal().path("value").textValue());
        }
        String scope = JournalWindowCoverage.watermarkScope(
            key.ruleId(),
            progressScope(),
            dependency.id(),
            dependency.revision(),
            proof
        );
        return new JdbcJournalWatermarks.Candidate(
            scope,
            evidence.from(),
            evidence.until(),
            frontierAt,
            evidenceDigest,
            new VclWindowPlan.Window(window.startInclusive(), through)
        );
    }

    private String progressScope() {
        return VclCanonical.sha256(
            String.join(
                "\n",
                VclTimingPlan.VERSION,
                compilation.documentDigest(),
                compilation.registryDigest(),
                compilation.unitRegistryDigest(),
                snapshot.ownerScope,
                snapshot.grantPin.snapshotDigest(),
                snapshot.policyPin.snapshotDigest()
            )
        );
    }

    Optional<CoveredAggregate> evaluateCovered(
        ScalarValue subject,
        VclWindowPlan.Window window,
        Instant through,
        long minimumCheckpoint,
        java.util.function.BiFunction<Instant, Instant, UUID> discoverProof
    ) {
        boolean text = ScalarValue.hasType(subject.literal(), VclType.Kind.TEXT);
        validateWindow(text ? subject.literal().path("value").textValue() : "", window);
        boolean lowerBound = through.isBefore(window.endExclusive());
        if (
            !through.isAfter(window.startInclusive()) ||
            through.isAfter(window.endExclusive()) ||
            (lowerBound && !usesCountPrefixes())
        ) {
            throw new VclException("WINDOW_LOWER_BOUND_UNAVAILABLE", "");
        }
        var prefix = new VclWindowPlan.Window(window.startInclusive(), through);
        var due = timing.windowCloseDueAt(through);
        UUID proofId = discoverProof.apply(prefix.startInclusive(), due);
        if (proofId == null) return Optional.empty();
        var base =
            minimumCheckpoint > VclObservationReadiness.checkpoint(journal.capturedHeadCheckpoint())
                ? journal.atCheckpoint(Long.toString(minimumCheckpoint))
                : journal;
        var proof = base.coverage(proofId, prefix.startInclusive(), due, true);
        if (
            !proof.qualifiesEventTime() ||
            timing.classify(proof.evidence().until(), proof.acceptedAt()) ==
                VclTimingPlan.Admission.QUARANTINED_FUTURE
        ) return Optional.empty();
        var covered = base.forFinalization(proof);
        var retained = reduction.read(
            covered,
            RuleCompilationSnapshot.MAX_RETAINED_WINDOW_BYTES,
            prefix
        );
        // The reducer still checks the assigned calendar or rolling window. Only the supplied input
        // is clipped.
        var evaluated = reduction.reduce(retained, subject, window, lowerBound);
        var predicate = JournalWindowDecision.compileTyped(
            compilation,
            aggregateNode,
            decimalPolicy,
            owner,
            subject
        );
        var decision = lowerBound
            ? predicate.evaluateLowerBound(evaluated.localValue())
            : predicate.evaluate(evaluated.localValue());
        if (!proof.equals(covered.coverage(proofId, prefix.startInclusive(), due))) {
            throw new VclException("WINDOW_COVERAGE_CHANGED", "");
        }
        owner.reauthorizeInputs();
        return Optional.of(
            new CoveredAggregate(
                through,
                covered.cut(),
                evaluated.inputDigest(),
                proof,
                evaluated.localValue(),
                decision
            )
        );
    }

    DurableJournalWindow durable(
        com.voltcanary.analytics.vcl.KeyedStateStore store,
        UUID executionEpoch,
        String subject,
        VclWindowPlan.Window window,
        UUID coverageProof,
        Runnable deploymentCheck,
        JournalWindowSource.Commit commit,
        String reviewedBundleDigest,
        java.util.function.Supplier<UUID> discoverProof
    ) {
        validateWindow(subject, window);
        UUID rule = UUID.fromString(snapshot.document.spec().path("ruleId").textValue());
        var decision = JournalWindowDecision.compile(
            compilation,
            aggregateNode,
            decimalPolicy,
            snapshot.metadata(),
            subject
        );
        var alertIntent =
            reviewedBundleDigest == null ? null : alertIntent(decision, reviewedBundleDigest);
        boolean finalizing = alertIntent != null;
        var source = input.source().config();
        var recipe = new DurableJournalWindow.Recipe(
            compilation.canonicalDocument(),
            aggregateNode.id(),
            UUID.fromString(source.path("bindingId").textValue()),
            source.path("schemaRevision").longValue(),
            journal.cut(),
            maximumMemberships,
            subject,
            window,
            coverageProof
        );
        var identity = JournalWindowIdentity.of(
            journal.accountId(),
            rule,
            executionEpoch,
            recipe,
            new JournalWindowIdentity.RulePins(
                plan.digest(),
                timing.digest(),
                decision.digest(),
                progressScope()
            ),
            finalizing
        );
        return new DurableJournalWindow(
            store,
            new RuleJournalWindowSource(
                this,
                subject,
                window,
                finalizing,
                discoverProof,
                deploymentCheck,
                commit
            ),
            identity,
            recipe,
            closeDueAt(window),
            decision,
            new JournalWindowCoverage(
                timing,
                compilation.accessScopeDigest(),
                progressScope(),
                rule,
                recipe
            ),
            alertIntent
        );
    }

    private DurableJournalWindow.AlertIntent alertIntent(
        JournalWindowDecision decision,
        String bundleDigest
    ) {
        requireOccurrenceDedup(decision);
        return new DurableJournalWindow.AlertIntent(
            bundleDigest,
            snapshot.grantPin.id(),
            snapshot.grantPin.revision(),
            snapshot.grantPin.snapshotDigest(),
            snapshot.policyPin.id(),
            snapshot.policyPin.snapshotDigest(),
            terminal(decision).config().path("severity").textValue()
        );
    }

    private VclCompilation.Node terminal(JournalWindowDecision decision) {
        return compilation
            .graph()
            .stream()
            .filter(node -> node.id().equals(decision.terminalId()))
            .findFirst()
            .orElseThrow();
    }

    private void requireOccurrenceDedup(JournalWindowDecision decision) {
        if (!OCCURRENCE_DEDUP.equals(terminal(decision).config().path("dedup").textValue())) {
            throw new VclException("WINDOW_ALERT_DEDUP_UNSUPPORTED", "");
        }
    }

    /**
     * Read the plan's original source cut under fresh ownership and the original field
     * snapshot.grant.
     */
    public VclObservationPage readPage(String afterCheckpoint, int limit) {
        snapshot.reauthorize();
        var page = journal.readPage(afterCheckpoint, limit);
        snapshot.reauthorize();
        return page;
    }

    /** Materialize the complete retained generation prefix within row and encoded-byte bounds. */
    public RetainedWindowInput readRetainedInput(long encodedByteBudget) {
        return reduction.read(journal, encodedByteBudget, null);
    }

    /** Evaluate one exact subject/window over the retained prefix for diagnostics. */
    public WindowPreview preview(
        String subject,
        VclWindowPlan.Window window,
        long encodedByteBudget
    ) {
        return preview(subject, window, encodedByteBudget, false);
    }

    WindowPreview preview(ScalarValue subject, VclWindowPlan.Window window, long byteBudget) {
        validateWindow(
            ScalarValue.hasType(subject.literal(), VclType.Kind.TEXT)
                ? subject.literal().path("value").textValue()
                : "",
            window
        );
        var evaluation = reduction.reduce(
            reduction.read(journal, byteBudget, window),
            subject,
            window,
            false
        );
        owner.reauthorizeInputs();
        return evaluation;
    }

    WindowPreview preview(
        String subject,
        VclWindowPlan.Window window,
        long encodedByteBudget,
        boolean ranged
    ) {
        validateWindow(subject, window);
        var retained = reduction.read(journal, encodedByteBudget, ranged ? window : null);
        var evaluated = reduction.reduce(retained, textSubject(subject), window, false);
        snapshot.reauthorize();
        return prepared == null
            ? new WindowPreview(retained.inputDigest(), evaluated.localValue())
            : evaluated;
    }

    static ScalarValue textSubject(String subject) {
        return ScalarValue.known(
            RuleCompilationSnapshot.PARSER,
            JsonNodeFactory.instance
                .objectNode()
                .put("type", "TEXT")
                .put("value", subject)
                .toString()
        );
    }

    private void validateWindow(String subject, VclWindowPlan.Window window) {
        if (
            subject == null ||
            subject.codePointCount(0, subject.length()) > 512 ||
            !java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(subject)
        ) {
            throw new VclException("WINDOW_SUBJECT_INVALID", "");
        }
        if (window == null || !plan.windows().assign(window.startInclusive()).contains(window)) {
            throw new VclException("AGGREGATE_WINDOW_CHANGED", "");
        }
    }
}

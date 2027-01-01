package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.SpatialFeatureSnapshot;
import com.voltcanary.analytics.vcl.VclDurationWitnessKernel;
import com.voltcanary.analytics.vcl.VclJournalInputPlan;
import com.voltcanary.analytics.vcl.VclSessionAbsenceKernel;
import com.voltcanary.analytics.vcl.VclTimingPlan;
import com.voltcanary.analytics.vcl.VclWindowPlan;
import com.voltcanary.analytics.vcl.VclWindowSessionKernel;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclCompilation;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclGraphMethod;
import com.voltcanary.vcl.VclObservationReadiness;
import com.voltcanary.vcl.VclSourceBindingProfile;
import com.voltcanary.vcl.VclSourceCoverage;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

final class RuleSessionPreparation {

    record SessionObservation<T>(KeyedStateStore.Key key, T value, boolean included) {}

    record UnresolvedSessionInput(
        String subject,
        String occurrence,
        Instant at,
        long maximumAgeUs,
        VclTimingPlan timing
    ) {}

    record SessionAbsenceInput(
        VclSessionAbsenceKernel.InputCut cut,
        VclSourceCoverage proof,
        long lastRelevantCheckpoint
    ) {}

    private static final int REQUIRED_PROFILE_METHODS = 5;

    private final RuleCompilationSnapshot snapshot;

    RuleSessionPreparation(RuleCompilationSnapshot snapshot) {
        this.snapshot = snapshot;
    }

    static Optional<UnresolvedSessionInput> unresolvedSessionInput(
        JsonNode event,
        UUID subjectField,
        UUID occurrenceField,
        long maximumAgeUs,
        VclTimingPlan timing,
        VclJournalInputPlan input
    ) {
        UUID id = UUID.fromString(event.path("inputEventId").textValue());
        var at = Instant.parse(event.path("eventTime").textValue());
        var recorded = Instant.parse(event.path("recordedAt").textValue());
        if (timing.classify(at, recorded) == VclTimingPlan.Admission.QUARANTINED_FUTURE) {
            return Optional.empty();
        }
        var subject = ObservationFields.identity(event, subjectField, id);
        var occurrence = ObservationFields.identity(event, occurrenceField, id);
        if (
            (subject != null && occurrence != null) ||
            input.select(ObservationFields.all(event, id)) == VclJournalInputPlan.Selection.EXCLUDED
        ) {
            return Optional.empty();
        }
        return Optional.of(
            new UnresolvedSessionInput(subject, occurrence, at, maximumAgeUs, timing)
        );
    }

    RuleSessionBatch prepareWindowSession(VclCompiler compiler, String nodeId) {
        var compilation = snapshot.compile(compiler);
        var node = compilation
            .graph()
            .stream()
            .filter(
                candidate ->
                    nodeId.equals(candidate.id()) &&
                    candidate.method() == VclGraphMethod.WINDOW_SESSION
            )
            .findFirst()
            .orElseThrow(() -> new VclException("SESSION_OPERATOR_REQUIRED", ""));
        var input = VclJournalInputPlan.compile(compilation, node, snapshot.metadata());
        var source = input.source();
        var target = new SourceBindingSnapshots.Target(
            UUID.fromString(source.config().path("bindingId").textValue()),
            source.config().path("schemaRevision").longValue()
        );
        var journal = snapshot.journals.get(target);
        if (journal == null) {
            throw new VclException("SOURCE_CAPTURE_UNAVAILABLE", "");
        }
        var plan = VclWindowSessionKernel.compile(compilation, nodeId, snapshot.metadata());
        return new RuleSessionBatch(
            snapshot,
            plan,
            VclTimingPlan.compile(compilation),
            journal,
            input
        );
    }

    <T> List<T> sessionReplayRows(
        SourceCaptureSnapshot journal,
        RuleDeployment deployment,
        Instant from,
        Instant through,
        Function<JsonNode, Optional<T>> route
    ) {
        var boundary = deployment.start().boundary();
        if (deployment.resumeFrom() != null && deployment.resumeFrom().isAfter(boundary)) {
            boundary = deployment.resumeFrom();
        }
        if (from.isBefore(boundary)) {
            from = boundary;
        }
        var until = through.plus(1, ChronoUnit.MICROS);
        var result = new ArrayList<T>();
        JournalRangeReader.read(
            journal,
            from,
            until,
            RuleCompilationSnapshot.MAX_RETAINED_WINDOW_BYTES,
            event ->
                route.apply(event).ifPresent(value -> {
                    if (result.size() >= VclDurationWitnessKernel.MAX_INPUTS) {
                        throw new VclException("SESSION_REPLAY_INPUT_LIMIT", "");
                    }
                    result.add(value);
                })
        );
        snapshot.reauthorize();
        return List.copyOf(result);
    }

    RuleZoneBatch prepareZoneSession(VclCompiler compiler, String nodeId) {
        var compilation = snapshot.compile(compiler);
        var node = compilation
            .graph()
            .stream()
            .filter(
                candidate ->
                    nodeId.equals(candidate.id()) &&
                    candidate.method() == VclGraphMethod.ZONE_SESSION
            )
            .findFirst()
            .orElseThrow(() -> new VclException("SESSION_OPERATOR_REQUIRED", ""));
        var input = VclJournalInputPlan.compile(compilation, node, snapshot.metadata());
        var source = input.source();
        var target = new SourceBindingSnapshots.Target(
            UUID.fromString(source.config().path("bindingId").textValue()),
            source.config().path("schemaRevision").longValue()
        );
        var journal = snapshot.journals.get(target);
        if (journal == null) {
            throw new VclException("SOURCE_CAPTURE_UNAVAILABLE", "");
        }
        return new RuleZoneBatch(snapshot, compilation, node, journal, input);
    }

    VclSessionAbsenceKernel.Plan prepareSessionAbsence(
        VclCompiler compiler,
        String nodeId,
        VclDurationWitnessKernel.HoldContract hold,
        SpatialFeatureSnapshot geometry,
        UUID zone
    ) {
        return VclSessionAbsenceKernel.compile(
            snapshot.compile(compiler),
            nodeId,
            snapshot.metadata(),
            hold,
            geometry,
            zone
        );
    }

    List<UUID> retainedWindowReferences(JsonNode result, Instant windowStart, Instant now) {
        snapshot.reauthorize();
        if (!now.isBefore(windowStart.plus(snapshot.policy.retentionDays(), ChronoUnit.DAYS))) {
            return List.of();
        }
        var evidence = result.path("evidence");
        if (!evidence.isArray()) {
            throw new VclException("WINDOW_MEASURE_CHANGED", "");
        }
        var references = new LinkedHashSet<UUID>();
        try {
            for (var item : evidence) {
                references.add(UUID.fromString(item.textValue()));
                if (references.size() >= snapshot.policy.observationReferenceLimit()) {
                    break;
                }
            }
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw new VclException("WINDOW_MEASURE_CHANGED", "");
        }
        return List.copyOf(references);
    }

    String sessionEvaluatorPlanDigest(
        VclCompiler compiler,
        Supplier<List<SpatialFeatureSnapshot>> circles,
        String bundleDigest
    ) {
        var compilation = snapshot.compile(compiler);
        boolean zone = requireEvaluatorProfile(compilation);
        var absence = compilation
            .graph()
            .stream()
            .filter(node -> node.method() == VclGraphMethod.ABSENT_WITHIN)
            .findFirst()
            .orElseThrow();
        sessionAlertIntent(absence.id(), bundleDigest).orElseThrow(() ->
            new VclException("EVALUATOR_PROFILE_UNAVAILABLE", "")
        );
        var metadata = snapshot.metadata();
        var plans = zone
            ? zonePlans(compilation, absence.id(), metadata, circles)
            : List.of(VclSessionAbsenceKernel.compile(compilation, absence.id(), metadata, null));
        if (plans.isEmpty()) {
            throw new VclException("EVALUATOR_PROFILE_UNAVAILABLE", "");
        }
        var digests = plans
            .stream()
            .map(plan ->
                VclCanonical.sha256(
                    String.join(
                        "\n",
                        plan.sessionDigest(),
                        plan.timing().digest(),
                        plan.witness().digest()
                    )
                )
            )
            .sorted()
            .toList();
        snapshot.reauthorize();
        return VclCanonical.sha256(
            String.join(
                "\n",
                "DIRECT_JOURNAL_SESSION_EVALUATOR/1",
                compilation.semanticDigest(),
                compilation.accessScopeDigest(),
                String.join("\n", digests)
            )
        );
    }

    /** Whether the only session operator of the direct journal profile is a zone session. */
    private static boolean requireEvaluatorProfile(VclCompilation compilation) {
        var methods = compilation
            .graph()
            .stream()
            .map(VclCompilation.Node::method)
            .filter(method -> method != VclGraphMethod.FILTER)
            .toList();
        boolean zone = methods.contains(VclGraphMethod.ZONE_SESSION);
        if (
            methods.size() != REQUIRED_PROFILE_METHODS ||
            !Set.copyOf(methods).equals(
                Set.of(
                    VclGraphMethod.READ_STREAM,
                    zone ? VclGraphMethod.ZONE_SESSION : VclGraphMethod.WINDOW_SESSION,
                    VclGraphMethod.OBSERVED_WITHIN,
                    VclGraphMethod.ABSENT_WITHIN,
                    VclGraphMethod.EMIT_ALERT
                )
            )
        ) {
            throw new VclException("EVALUATOR_PROFILE_UNAVAILABLE", "");
        }
        return zone;
    }

    private static List<VclSessionAbsenceKernel.Plan> zonePlans(
        VclCompilation compilation,
        String absenceId,
        RuleOwnerMetadata metadata,
        Supplier<List<SpatialFeatureSnapshot>> circles
    ) {
        requireOccurrenceRouting(compilation, metadata);
        var plans = new ArrayList<VclSessionAbsenceKernel.Plan>();
        for (var geometry : circles.get()) {
            for (UUID id : geometry.circles().keySet()) {
                plans.add(
                    VclSessionAbsenceKernel.compile(
                        compilation,
                        absenceId,
                        metadata,
                        null,
                        geometry,
                        id
                    )
                );
            }
        }
        return plans;
    }

    /** The source must route its rows by the fields that identify a session of the rule. */
    private static void requireOccurrenceRouting(
        VclCompilation compilation,
        RuleOwnerMetadata metadata
    ) {
        var session = compilation
            .graph()
            .stream()
            .filter(node -> node.method() == VclGraphMethod.ZONE_SESSION)
            .findFirst()
            .orElseThrow();
        var input = VclJournalInputPlan.compile(compilation, session, metadata).source();
        var binding = metadata
            .binding(
                UUID.fromString(input.config().path("bindingId").textValue()),
                input.config().path("schemaRevision").longValue()
            )
            .orElseThrow(() -> new VclException("SESSION_SOURCE_CHANGED", ""));
        var routing = VclSourceBindingProfile.occurrenceFields(binding.definition()).orElseThrow(
            () -> new VclException("SESSION_OCCURRENCE_ROUTING_UNAVAILABLE", "")
        );
        if (
            !routing
                .subject()
                .toString()
                .equals(session.config().path("subjectFieldId").textValue()) ||
            !routing
                .occurrence()
                .toString()
                .equals(session.config().path("occurrenceFieldId").textValue())
        ) {
            throw new VclException("SESSION_OCCURRENCE_ROUTING_MISMATCH", "");
        }
    }

    Optional<DurableJournalWindow.AlertIntent> sessionAlertIntent(
        String nodeId,
        String bundleDigest
    ) {
        for (var node : snapshot.document.spec().path("nodes")) {
            if (
                !VclGraphMethod.EMIT_ALERT.matches(node.path("method")) ||
                !nodeId.equals(node.at("/inputs/decisions").textValue())
            ) {
                continue;
            }
            var config = node.path("config");
            if (
                !"RULE_SUBJECT_OCCURRENCE".equals(config.path("dedup").textValue()) ||
                !snapshot.policyPin
                    .id()
                    .toString()
                    .equals(config.path("evidencePolicyId").textValue())
            ) {
                throw new VclException("SESSION_ALERT_POLICY_UNSUPPORTED", "");
            }
            return Optional.of(
                new DurableJournalWindow.AlertIntent(
                    bundleDigest,
                    snapshot.grantPin.id(),
                    snapshot.grantPin.revision(),
                    snapshot.grantPin.snapshotDigest(),
                    snapshot.policyPin.id(),
                    snapshot.policyPin.snapshotDigest(),
                    config.path("severity").textValue()
                )
            );
        }
        return Optional.empty();
    }

    SessionAbsenceInput sessionPreviewFacts(
        VclSessionAbsenceKernel.Plan plan,
        KeyedStateStore.Key key,
        VclWindowPlan.Window window,
        UUID proofId
    ) {
        var source = plan.source();
        var journal = snapshot.journals.get(
            new SourceBindingSnapshots.Target(source.id(), source.revision())
        );
        if (journal == null) {
            throw new VclException("SOURCE_CAPTURE_UNAVAILABLE", "");
        }
        var facts = readSessionAbsenceInput(
            plan,
            key,
            window.endExclusive().minus(1, ChronoUnit.MICROS),
            window.startInclusive(),
            window,
            journal.capturedHeadCheckpoint(),
            null,
            false
        );
        var proof = sessionPreviewProof(plan, window, proofId);
        return new SessionAbsenceInput(facts.cut(), proof, facts.lastRelevantCheckpoint());
    }

    VclSourceCoverage sessionPreviewProof(
        VclSessionAbsenceKernel.Plan plan,
        VclWindowPlan.Window window,
        UUID proofId
    ) {
        if (proofId == null) {
            return null;
        }
        var source = plan.source();
        var journal = snapshot.journals.get(
            new SourceBindingSnapshots.Target(source.id(), source.revision())
        );
        if (journal == null) {
            throw new VclException("SOURCE_CAPTURE_UNAVAILABLE", "");
        }
        return journal.coverage(
            proofId,
            window.startInclusive(),
            plan.timing().windowCloseDueAt(window.endExclusive())
        );
    }

    SessionAbsenceInput readSessionAbsenceInput(
        VclSessionAbsenceKernel.Plan plan,
        KeyedStateStore.Key key,
        Instant readEnd,
        Instant replayStart,
        VclWindowPlan.Window coverageWindow,
        String closingCheckpoint,
        UUID proofId,
        boolean speculative
    ) {
        snapshot.reauthorize();
        var source = plan.source();
        var journal = snapshot.journals.get(
            new SourceBindingSnapshots.Target(source.id(), source.revision())
        );
        if (journal == null || !journal.accountId().equals(key.accountId())) {
            throw new VclException("SOURCE_CAPTURE_UNAVAILABLE", "");
        }
        var closingCut = journal.atCheckpoint(closingCheckpoint);
        var proof =
            proofId == null
                ? null
                : closingCut.coverage(
                      proofId,
                      coverageWindow.startInclusive(),
                      plan.timing().windowCloseDueAt(coverageWindow.endExclusive()),
                      true
                  );
        var input = speculative
            ? closingCut.atCurrentHead()
            : proof != null && proof.qualifiesEventTime()
              ? closingCut.forFinalization(proof)
              : closingCut;
        // The journal range is half-open. Include the actual close observation at microsecond
        // precision.
        var until = readEnd.plus(1, ChronoUnit.MICROS);
        var rows = new SessionInputRows(
            plan,
            key,
            coverageWindow.startInclusive(),
            VclObservationReadiness.checkpoint(closingCheckpoint)
        );
        JournalRangeReader.read(
            input,
            replayStart,
            until,
            RuleCompilationSnapshot.MAX_RETAINED_WINDOW_BYTES,
            rows::accept
        );
        snapshot.reauthorize();
        return new SessionAbsenceInput(rows.cut(input), proof, rows.lastRelevantCheckpoint());
    }
}

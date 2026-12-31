package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.analytics.vcl.DurableSustained;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.analytics.vcl.VclDurationWitnessKernel;
import com.voltcanary.analytics.vcl.VclSustainedPlan;
import com.voltcanary.analytics.vcl.VclWindowPlan;
import com.voltcanary.analytics.vcl.VclWindowSessionKernel;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclCompilation;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclGraphMethod;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

final class RuleSustainedPreparation {

    record SustainedPreview(
        String cutDigest,
        String inputDigest,
        VclDurationWitnessKernel.Result result,
        List<VclDurationWitnessKernel.Episode> episodes
    ) {
        SustainedPreview {
            episodes = List.copyOf(episodes);
        }
    }

    private static final int REQUIRED_PROFILE_METHODS = 3;

    private final RuleCompilationSnapshot snapshot;

    RuleSustainedPreparation(RuleCompilationSnapshot snapshot) {
        this.snapshot = snapshot;
    }

    VclSustainedPlan prepareSustained(VclCompiler compiler, String nodeId) {
        return VclSustainedPlan.compile(snapshot.compile(compiler), nodeId, snapshot.metadata());
    }

    String sustainedEvaluatorPlanDigest(VclCompiler compiler, String nodeId, String bundleDigest) {
        var compilation = snapshot.compile(compiler);
        var methods = compilation
            .graph()
            .stream()
            .map(VclCompilation.Node::method)
            .filter(method -> method != VclGraphMethod.FILTER)
            .toList();
        if (
            methods.size() != REQUIRED_PROFILE_METHODS ||
            !Set.copyOf(methods).equals(
                Set.of(
                    VclGraphMethod.READ_STREAM,
                    VclGraphMethod.SUSTAINED,
                    VclGraphMethod.EMIT_ALERT
                )
            )
        ) {
            throw new VclException("EVALUATOR_PROFILE_UNAVAILABLE", "");
        }
        snapshot
            .sessions()
            .sessionAlertIntent(nodeId, bundleDigest)
            .orElseThrow(() -> new VclException("EVALUATOR_PROFILE_UNAVAILABLE", ""));
        var plan = VclSustainedPlan.compile(compilation, nodeId, snapshot.metadata());
        var journal = snapshot.journals.get(
            new SourceBindingSnapshots.Target(plan.binding(), plan.schemaRevision())
        );
        if (journal == null || plan.timing().requiredInputs().size() != 1) {
            throw new VclException("EVALUATOR_PROFILE_UNAVAILABLE", "");
        }
        snapshot.reauthorize();
        return VclCanonical.sha256(
            String.join(
                "\n",
                "DIRECT_JOURNAL_SUSTAINED_EVALUATOR/1",
                DurableSustained.PROFILE,
                compilation.semanticDigest(),
                compilation.accessScopeDigest(),
                plan.digest(),
                plan.timing().digest(),
                journal.cutDigest()
            )
        );
    }

    void observeSustained(
        VclSustainedPlan plan,
        String nodeId,
        RuleDeployment deployment,
        JdbcKeyedStateStore store,
        JsonNode event,
        UUID holder,
        Runnable deploymentCheck
    ) {
        var start = snapshot.journals.get(
            new SourceBindingSnapshots.Target(plan.binding(), plan.schemaRevision())
        );
        if (start == null || !start.accountId().equals(deployment.account())) {
            throw new VclException("SOURCE_CAPTURE_UNAVAILABLE", "");
        }
        var at = Instant.parse(event.path("eventTime").textValue());
        if (!deployment.includesWindow(at)) {
            return;
        }
        UUID id = UUID.fromString(event.path("inputEventId").textValue());
        var subject = ObservationFields.identity(event, plan.subjectField(), id);
        if (subject == null) {
            return;
        }
        var sample = sustainedSample(event, id, at);
        if (plan.excludes(sample)) {
            return;
        }
        var journal = start.atCheckpoint(event.path("checkpoint").textValue());
        var key = sustainedKey(journal, deployment.epoch(), nodeId, subject);
        var durable = new DurableSustained(
            store,
            plan,
            key,
            deployment.bundleDigest(),
            () -> {
                snapshot.reauthorize();
                deploymentCheck.run();
            },
            (target, lease, transition, openedAt) ->
                store.commitReviewedInput(target, lease, transition, openedAt, deployment)
        );
        durable.observe(
            sample,
            VclCanonical.sha256(VclCanonical.encode(event)),
            snapshot.scope,
            holder,
            new DurableSustained.JournalPin(
                journal.inputGeneration(),
                journal.capturedHeadCheckpoint()
            ),
            (from, through) -> sustainedHistory(journal, plan, key, from, through)
        );
    }

    List<VclSustainedPlan.Sample> sustainedHistory(
        SourceCaptureSnapshot journal,
        VclSustainedPlan plan,
        KeyedStateStore.Key key,
        Instant from,
        Instant through
    ) {
        var rows = new ArrayList<VclSustainedPlan.Sample>();
        var until = through.plus(1, ChronoUnit.MICROS);
        JournalRangeReader.read(
            journal,
            from,
            until,
            RuleCompilationSnapshot.MAX_RETAINED_WINDOW_BYTES,
            event -> {
                UUID id = UUID.fromString(event.path("inputEventId").textValue());
                var subject = ObservationFields.identity(event, plan.subjectField(), id);
                if (subject != null && !key.subjectDigest().equals(subject)) {
                    return;
                }
                var sample = sustainedSample(
                    event,
                    id,
                    Instant.parse(event.path("eventTime").textValue())
                );
                if (plan.excludes(sample)) {
                    return;
                }
                if (subject == null) {
                    throw new VclException("WITNESS_SUBJECT_UNKNOWN", "");
                }
                if (rows.size() >= VclDurationWitnessKernel.MAX_INPUTS) {
                    throw new VclException("WITNESS_INPUT_LIMIT", "");
                }
                rows.add(sample);
            }
        );
        return rows;
    }

    static VclSustainedPlan.Sample sustainedSample(JsonNode event, UUID id, Instant at) {
        return new VclSustainedPlan.Sample(
            id,
            at,
            Instant.parse(event.path("recordedAt").textValue()),
            ObservationFields.all(event, id)
        );
    }

    SustainedPreview previewDirectSustained(
        VclCompiler compiler,
        String nodeId,
        UUID previewEpoch,
        ScalarValue subject,
        VclWindowPlan.Window window,
        long byteBudget
    ) {
        var plan = prepareSustained(compiler, nodeId);
        var journal = snapshot.journals.get(
            new SourceBindingSnapshots.Target(plan.binding(), plan.schemaRevision())
        );
        if (journal == null) {
            throw new VclException("SOURCE_CAPTURE_UNAVAILABLE", "");
        }
        var key = sustainedKey(
            journal,
            previewEpoch,
            nodeId,
            VclWindowSessionKernel.identity(subject)
        );
        return previewSustained(plan, journal, key, window, byteBudget);
    }

    KeyedStateStore.Key sustainedKey(
        SourceCaptureSnapshot journal,
        UUID epoch,
        String nodeId,
        String subject
    ) {
        return new KeyedStateStore.Key(
            journal.accountId(),
            UUID.fromString(snapshot.document.spec().path("ruleId").textValue()),
            epoch,
            subject,
            VclCanonical.sha256(
                "VCL_SUSTAINED_CURSOR/1\n" + nodeId + "\n" + journal.inputGeneration()
            )
        );
    }

    SustainedPreview previewSustained(
        VclSustainedPlan plan,
        SourceCaptureSnapshot journal,
        KeyedStateStore.Key key,
        VclWindowPlan.Window window,
        long byteBudget
    ) {
        if (byteBudget <= 0 || byteBudget > RuleCompilationSnapshot.MAX_RETAINED_WINDOW_BYTES) {
            throw new VclException("WINDOW_INPUT_BYTE_BUDGET_INVALID", "");
        }
        if (journal == null || !journal.accountId().equals(key.accountId())) {
            throw new VclException("SOURCE_CAPTURE_UNAVAILABLE", "");
        }
        var until = window.endExclusive().plus(1, ChronoUnit.MICROS);
        String cut = journal.cutDigest();
        var fingerprints = new StringBuilder(
            String.join(
                "\n",
                "RULE_SUSTAINED_JOURNAL/1",
                cut,
                plan.digest(),
                key.digest(),
                window.startInclusive().toString(),
                window.endExclusive().toString()
            )
        );
        var input = new SustainedInput(plan, key.subjectDigest(), fingerprints);
        JournalRangeReader.read(journal, window.startInclusive(), until, byteBudget, input::accept);
        var evaluation = plan.episodes(key, window, input.rows, snapshot.scope);
        if (input.unresolved != null && !evaluation.result().value().isFailure()) {
            var evidence = List.of(input.unresolved);
            evaluation = new VclDurationWitnessKernel.Episodes(
                new VclDurationWitnessKernel.Result(
                    ScalarValue.unknown("WITNESS_SUBJECT_UNKNOWN", evidence),
                    0,
                    null,
                    null,
                    evidence
                ),
                List.of()
            );
        }
        snapshot.reauthorize();
        return new SustainedPreview(
            cut,
            VclCanonical.sha256(fingerprints.toString()),
            evaluation.result(),
            evaluation.occurrences()
        );
    }

    /** The samples of one subject and the digest text of every row that could change them. */
    private static final class SustainedInput {

        private final VclSustainedPlan plan;
        private final String subjectDigest;
        private final StringBuilder fingerprints;
        private final List<VclSustainedPlan.Sample> rows = new ArrayList<>();
        private final Set<UUID> ids = new HashSet<>();
        private UUID unresolved;

        private SustainedInput(
            VclSustainedPlan plan,
            String subjectDigest,
            StringBuilder fingerprints
        ) {
            this.plan = plan;
            this.subjectDigest = subjectDigest;
            this.fingerprints = fingerprints;
        }

        private void accept(JsonNode event) {
            UUID id = UUID.fromString(event.path("inputEventId").textValue());
            if (!ids.add(id)) {
                throw new VclException("WINDOW_INPUT_EVENT_DUPLICATE", "");
            }
            var subject = ObservationFields.identity(event, plan.subjectField(), id);
            if (subject != null && !subjectDigest.equals(subject)) {
                return;
            }
            var sample = sustainedSample(
                event,
                id,
                Instant.parse(event.path("eventTime").textValue())
            );
            if (plan.excludes(sample)) {
                return;
            }
            fingerprints.append('\n').append(VclCanonical.sha256(VclCanonical.encode(event)));
            if (subject == null) {
                if (unresolved == null) {
                    unresolved = id;
                }
                return;
            }
            if (rows.size() >= VclDurationWitnessKernel.MAX_INPUTS) {
                throw new VclException("WITNESS_INPUT_LIMIT", "");
            }
            rows.add(sample);
        }
    }
}

package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.analytics.vcl.CompilationOwnerValidation.ResourceKind;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.RuleDeploymentState;
import com.voltcanary.analytics.vcl.RuleStartCheckpoint;
import com.voltcanary.analytics.vcl.SpatialFeatureSnapshot;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclDatasetDescription;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclParser;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Restores the exact reviewed start inputs using scoped machine owner reads. */
@Component
final class WorkerStartCheckpoints {

    private static final int MAX_CIRCLES = 16;

    private final JdbcRuleDeployments deployments;
    private final WorkerSourceCaptureSnapshots captures;
    private final WorkerSourceCaptureReads metadata;
    private final WorkerDatasetAsOfReads references;
    private final WorkerGrantReads grants;
    private final WorkerPolicyReads policies;
    private final NativeAsOfOwner asOf;
    private final WorkerCircleReads circles;

    WorkerStartCheckpoints(
        JdbcRuleDeployments deployments,
        WorkerSourceCaptureSnapshots captures,
        WorkerSourceCaptureReads metadata,
        WorkerDatasetAsOfReads references,
        WorkerGrantReads grants,
        WorkerPolicyReads policies,
        NativeAsOfOwner asOf,
        WorkerCircleReads circles
    ) {
        this.deployments = deployments;
        this.captures = captures;
        this.metadata = metadata;
        this.references = references;
        this.grants = grants;
        this.policies = policies;
        this.asOf = asOf;
        this.circles = circles;
    }

    RuleStartCheckpoint restore(UUID account, UUID epoch, VclCompiler compiler, long inputBudget) {
        var candidate = deployments
            .find(account, epoch)
            .orElseThrow(() -> new VclException("DEPLOYMENT_UNAVAILABLE", ""));
        if (!candidate.permitsOwnerInspection() || candidate.start() == null || inputBudget <= 0) {
            throw new VclException("START_CHECKPOINT_UNAVAILABLE", "");
        }
        return restore(candidate, compiler, inputBudget).checkpoint();
    }

    List<RuleDeployment> pending(int limit, int offset) {
        return deployments.pendingEvaluatorReadiness(limit, offset);
    }

    RuleCompilationSnapshots.PreparedStart restoreWindowReferences(
        RuleDeployment candidate,
        VclCompiler compiler
    ) {
        return restoreWindowReferences(candidate, compiler, Map.of());
    }

    RuleCompilationSnapshots.PreparedStart restoreWindowReferences(
        RuleDeployment candidate,
        VclCompiler compiler,
        Map<String, RuleStartCheckpoint.ReferencePin> override
    ) {
        var restored = restore(candidate, compiler, Long.MAX_VALUE);
        if (
            restored.intervalNodes().size() + restored.windowNodes().size() != 1 ||
            restored.lookups() == null
        ) {
            throw new VclException("INTERVAL_REFERENCE_CHANGED", "");
        }
        if (override.isEmpty()) {
            return new RuleCompilationSnapshots.PreparedStart(
                restored.checkpoint(),
                restored.lookups(),
                restored.lookups().compilation()
            );
        }
        if (!restored.checkpoint().references().keySet().equals(override.keySet())) {
            throw new VclException("INTERVAL_REFERENCE_CHANGED", "");
        }
        var lookup = restored
            .snapshot()
            .prepareLookups(
                compiler,
                asOf,
                references.transport(candidate.account(), candidate.epoch()),
                RuleStartCheckpointRecipe.selections(override)
            );
        if (!lookup.referenceStartPins().equals(override)) {
            throw new VclException("INTERVAL_REFERENCE_CHANGED", "");
        }
        return new RuleCompilationSnapshots.PreparedStart(
            restored.checkpoint(),
            lookup,
            lookup.compilation()
        );
    }

    void acknowledge(RuleDeployment candidate, VclCompiler compiler) {
        if (candidate.state() != RuleDeploymentState.ACTIVATING || candidate.start() == null) {
            throw new VclException("DEPLOYMENT_CHANGED", "");
        }
        var restored = restore(candidate, compiler, Long.MAX_VALUE);
        var checkpoint = restored.checkpoint();
        String planDigest = new RuleEvaluatorPlans(restored.snapshot()).digest(
            compiler,
            checkpoint,
            restored.lookups(),
            () -> circleSnapshots(candidate, restored),
            candidate.bundleDigest()
        );
        String readiness = VclCanonical.sha256(
            String.join("\n", candidate.bundleDigest(), checkpoint.digest(), planDigest)
        );
        deployments.acknowledgeEvaluatorReadiness(
            candidate,
            new EvaluatorReadiness(candidate.bundleDigest(), checkpoint.digest(), readiness)
        );
    }

    private List<SpatialFeatureSnapshot> circleSnapshots(
        RuleDeployment candidate,
        Restored restored
    ) {
        if (restored.circles().isEmpty() || restored.circles().size() > MAX_CIRCLES) {
            throw new VclException("EVALUATOR_PROFILE_UNAVAILABLE", "");
        }
        return restored
            .circles()
            .stream()
            .map(pin -> {
                var current = circles.current(
                    candidate,
                    pin.id(),
                    pin.revision(),
                    restored.snapshot().sessionScope()
                );
                if (!current.circles().containsKey(pin.id())) {
                    throw new VclException("SPATIAL_REVISION_CHANGED", "");
                }
                return current;
            })
            .toList();
    }

    private record CirclePin(UUID id, long revision) {}

    private record Restored(
        RuleStartCheckpoint checkpoint,
        RuleCompilationSnapshot snapshot,
        List<String> windowNodes,
        List<String> intervalNodes,
        List<CirclePin> circles,
        RulePreparedLookups lookups
    ) {}

    private Restored restore(RuleDeployment candidate, VclCompiler compiler, long inputBudget) {
        UUID account = candidate.account();
        UUID epoch = candidate.epoch();
        var inputs = deployments.readStartRecipe(account, epoch).inputs();
        var bundle = deployments.storedBundle(candidate);
        var parser = new VclParser();
        var payload = bundle.json();
        var compiled = payload.path("compilation");
        if (
            !candidate.bundleDigest().equals(bundle.digest()) ||
            !inputs.documentDigest().equals(compiled.path("documentDigest").textValue()) ||
            !candidate.start().boundary().equals(inputs.boundary()) ||
            !candidate.start().checkpointDigest().equals(inputs.checkpointDigest())
        ) {
            throw new VclException("START_CHECKPOINT_CHANGED", "");
        }
        var document = parser.parse(compiled.path("canonicalDocument").textValue());
        var nodes = RuleStartNodes.of(compiled.path("graph"));
        nodes.requireInputs(inputs.cuts().keySet());
        var journals = journals(candidate, nodes.sources(), inputs.cuts(), inputBudget);
        var nativeData = nativeData(candidate, nodes.datasets());
        UUID policy = nodes.policies().iterator().next();
        var grant = new AutomationGrantSnapshot(grants.read(account, epoch), () ->
            grants.read(account, epoch)
        );
        var evidence = new EvidencePolicySnapshot(policies.read(account, epoch, policy), () ->
            policies.read(account, epoch, policy)
        );
        var snapshot = new RuleCompilationSnapshot(
            document,
            null,
            nativeData,
            grant,
            evidence,
            List.copyOf(nodes.sources()),
            List.copyOf(nodes.datasets()),
            journals
        );
        var prepared = RuleCompilationSnapshots.prepareStart(
            snapshot,
            compiler,
            asOf,
            references.transport(account, epoch),
            inputs.from(),
            inputs.boundary(),
            inputs.proofs(),
            inputs.references()
        );
        var result = prepared.checkpoint();
        bundle.verifyCompiledDependencies(prepared.compilation());
        result.verifyBundleInputs(bundle);
        if (
            !result.digest().equals(inputs.checkpointDigest()) ||
            deployments.find(account, epoch).filter(candidate::equals).isEmpty()
        ) {
            throw new VclException("START_CHECKPOINT_CHANGED", "");
        }
        return new Restored(
            result,
            snapshot,
            nodes.windows(),
            nodes.intervals(),
            circlePins(payload),
            prepared.lookups()
        );
    }

    private Map<SourceBindingSnapshots.Target, SourceCaptureSnapshot> journals(
        RuleDeployment candidate,
        Set<SourceBindingSnapshots.Target> targets,
        Map<SourceBindingSnapshots.Target, RuleStartCheckpoint.JournalCut> cuts,
        long inputBudget
    ) {
        var journals = new LinkedHashMap<SourceBindingSnapshots.Target, SourceCaptureSnapshot>();
        long remaining = inputBudget;
        for (var target : targets) {
            var journal = captures.capture(
                candidate.account(),
                candidate.epoch(),
                target.id(),
                target.revision(),
                cuts.get(target)
            );
            remaining -= journal.retainedObservationCount();
            if (remaining < 0) {
                throw new VclException("JOURNAL_INPUT_BUDGET_EXCEEDED", "");
            }
            journals.put(target, journal);
        }
        return journals;
    }

    /** Null when the rule reads no dataset. */
    private NativeDatasetSnapshot nativeData(
        RuleDeployment candidate,
        Set<NativeDatasetSnapshots.Target> targets
    ) {
        UUID account = candidate.account();
        UUID epoch = candidate.epoch();
        var datasets = new LinkedHashMap<NativeDatasetSnapshots.Target, VclDatasetDescription>();
        targets.forEach(target ->
            datasets.put(
                target,
                metadata.datasetDescription(account, epoch, target.id(), target.revision())
            )
        );
        return datasets.isEmpty()
            ? null
            : new NativeDatasetSnapshot(datasets, target ->
                  metadata.datasetDescription(account, epoch, target.id(), target.revision())
              );
    }

    private static List<CirclePin> circlePins(JsonNode payload) {
        var spatial = new ArrayList<CirclePin>();
        for (var pin : payload.at("/ownerValidation/execution/resourceRevisions")) {
            if (ResourceKind.SPATIAL_FEATURE.matches(pin.path("kind"))) {
                spatial.add(
                    new CirclePin(
                        UUID.fromString(pin.path("id").textValue()),
                        pin.path("revision").longValue()
                    )
                );
            }
        }
        return List.copyOf(spatial);
    }
}

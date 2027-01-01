package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.CompilationOwnerValidation.ResourcePin;
import com.voltcanary.analytics.vcl.DurableSustained;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.RuleStartCheckpoint;
import com.voltcanary.analytics.vcl.SpatialFeatureSnapshot;
import com.voltcanary.analytics.vcl.VclDurationWitnessKernel;
import com.voltcanary.analytics.vcl.VclIntervalUnionKernel;
import com.voltcanary.analytics.vcl.VclIntervalUnionPlan;
import com.voltcanary.analytics.vcl.VclWindowAggregateKernel;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclCompilation;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclGraphMethod;
import com.voltcanary.vcl.VclMetadata;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class RuleBundleValidation {

    private static final long WORK_UNITS_PER_ROW = 64;
    private static final long INTERVAL_WORK_UNITS_PER_ROW = 1024;
    private static final long STATE_BUDGET_WINDOWS = 64;

    private final RuleCompilationSnapshot snapshot;

    RuleBundleValidation(RuleCompilationSnapshot snapshot) {
        this.snapshot = snapshot;
    }

    com.voltcanary.analytics.vcl.CompilationOwnerValidation bundleValidation(
        VclCompiler compiler,
        RuleCompilationSnapshots.PreparedStart prepared,
        List<com.voltcanary.vcl.VclCircleRevision> circles
    ) {
        var compilation = prepared.compilation();
        var checkpoint = prepared.checkpoint();
        var plans = new RuleEvaluatorPlans(snapshot);
        var sustained = plans.nodes(VclGraphMethod.SUSTAINED);
        var windows = plans.nodes(VclGraphMethod.WINDOW_AGGREGATE);
        var intervals = plans.nodes(VclGraphMethod.INTERVAL_UNION_WINDOW);
        var sessions = plans.nodes(VclGraphMethod.WINDOW_SESSION);
        var zones = plans.nodes(VclGraphMethod.ZONE_SESSION);
        if (zones.isEmpty() != circles.isEmpty()) throw new VclException(
            "SPATIAL_REVISION_UNAVAILABLE",
            ""
        );
        if (
            sustained.size() + windows.size() + intervals.size() + sessions.size() + zones.size() !=
                1 ||
            checkpoint.source().sources().size() != 1 ||
            ((!sustained.isEmpty() || !sessions.isEmpty() || !zones.isEmpty()) &&
                prepared.lookups() != null) ||
            compilation
                .dependencies()
                .stream()
                .filter(dep -> dep.kind() == VclMetadata.Resource.BINDING)
                .count() != 1
        ) {
            throw new VclException("EVALUATOR_PROFILE_UNAVAILABLE", "");
        }
        Evaluator evaluator;
        if (!sessions.isEmpty() || !zones.isEmpty()) {
            evaluator = sessionEvaluator(compiler, prepared, circles, sessions, zones);
        } else if (!intervals.isEmpty()) {
            evaluator = intervalEvaluator(prepared, intervals.getFirst());
        } else if (windows.isEmpty()) {
            evaluator = sustainedEvaluator(compiler, checkpoint, sustained.getFirst());
        } else {
            evaluator = windowEvaluator(prepared, windows.getFirst());
        }
        var input = checkpoint.source().sources().getFirst();
        var journal = snapshot.journals.get(
            new SourceBindingSnapshots.Target(input.binding(), input.schemaRevision())
        );
        long work = Math.multiplyExact(
            Math.addExact(journal.retainedObservationCount(), evaluator.maxRows()),
            compilation.graph().size()
        );
        work = Math.multiplyExact(work, evaluator.fanout());
        var versions = new LinkedHashMap<VclGraphMethod, String>();
        compilation.graph().forEach(node -> versions.put(node.method(), evaluator.profile()));
        var execution = new com.voltcanary.analytics.vcl.CompilationOwnerValidation.ExecutionPins(
            snapshot.grantPin.id(),
            Map.of(input.binding(), input.proof().inputGeneration()),
            checkpoint.source().boundary().toString(),
            VclCanonical.sha256(evaluator.subjectField()),
            checkpoint.digest(),
            resources(checkpoint, circles),
            com.voltcanary.analytics.vcl.Wgs84ScalarKernel.VERSION,
            versions
        );
        long workPerRow = intervals.isEmpty() ? WORK_UNITS_PER_ROW : INTERVAL_WORK_UNITS_PER_ROW;
        var cost = new com.voltcanary.analytics.vcl.CompilationOwnerValidation.Cost(
            evaluator.fanout() * KeyedStateStore.MAX_STATE_BYTES,
            STATE_BUDGET_WINDOWS * KeyedStateStore.MAX_STATE_BYTES,
            work,
            workPerRow * evaluator.maxRows()
        );
        snapshot.reauthorize(prepared.lookups() != null);
        return new com.voltcanary.analytics.vcl.CompilationOwnerValidation(
            compilation.documentDigest(),
            compilation.accessScopeDigest(),
            checks(compilation, journal, checkpoint),
            execution,
            cost
        );
    }

    /** What the one stateful operator of the rule costs and which subject it follows. */
    private record Evaluator(String profile, String subjectField, long maxRows, long fanout) {}

    private Evaluator sessionEvaluator(
        VclCompiler compiler,
        RuleCompilationSnapshots.PreparedStart prepared,
        List<com.voltcanary.vcl.VclCircleRevision> circles,
        List<String> sessions,
        List<String> zones
    ) {
        snapshot.sessions().sessionEvaluatorPlanDigest(
            compiler,
            () ->
                circles
                    .stream()
                    .map(circle -> {
                        var shape = circle.geometry();
                        var geometry = new SpatialFeatureSnapshot.Circle(
                            circle.id(),
                            circle.revision(),
                            new SpatialFeatureSnapshot.Point(shape.longitude(), shape.latitude()),
                            new java.math.BigDecimal(shape.radiusMetres())
                        );
                        return new SpatialFeatureSnapshot(
                            snapshot.sessionScope(),
                            Map.of(circle.id(), geometry)
                        );
                    })
                    .toList(),
            prepared.checkpoint().digest()
        );
        var sessionId = zones.isEmpty() ? sessions.getFirst() : zones.getFirst();
        var session = prepared
            .compilation()
            .graph()
            .stream()
            .filter(node -> node.id().equals(sessionId))
            .findFirst()
            .orElseThrow()
            .config();
        return new Evaluator(
            zones.isEmpty()
                ? com.voltcanary.analytics.vcl.DurableWindowSession.PROFILE
                : com.voltcanary.analytics.vcl.DurableZoneSession.PROFILE,
            session.path("subjectFieldId").textValue() +
                "\n" +
                session.path("occurrenceFieldId").textValue(),
            VclDurationWitnessKernel.MAX_INPUTS,
            1
        );
    }

    private Evaluator intervalEvaluator(
        RuleCompilationSnapshots.PreparedStart prepared,
        String node
    ) {
        var compilation = prepared.compilation();
        var checkpoint = prepared.checkpoint();
        if (prepared.lookups() == null) {
            snapshot
                .intervals()
                .intervalEvaluatorPlanDigest(
                    compilation,
                    snapshot.metadata(),
                    null,
                    node,
                    checkpoint.digest()
                );
        } else {
            prepared.lookups().intervalEvaluatorPlanDigest(node, checkpoint.digest());
        }
        return new Evaluator(
            IntervalWindowSchedule.PROFILE,
            RuleIntervalPreparation.intervalOperator(compilation, node)
                .config()
                .path("subjectFieldId")
                .textValue(),
            VclIntervalUnionKernel.MAX_INPUTS,
            VclIntervalUnionPlan.MAX_WINDOW_FANOUT
        );
    }

    private Evaluator sustainedEvaluator(
        VclCompiler compiler,
        RuleStartCheckpoint checkpoint,
        String node
    ) {
        // The checkpoint digest is carried only in the validated alert intent.
        snapshot.sustained().sustainedEvaluatorPlanDigest(compiler, node, checkpoint.digest());
        return new Evaluator(
            DurableSustained.PROFILE,
            snapshot.sustained().prepareSustained(compiler, node).subjectField().toString(),
            VclDurationWitnessKernel.MAX_INPUTS,
            1
        );
    }

    private Evaluator windowEvaluator(
        RuleCompilationSnapshots.PreparedStart prepared,
        String node
    ) {
        var batch =
            prepared.lookups() == null
                ? snapshot
                      .windows()
                      .prepareJournalWindowBatch(
                          prepared.compilation(),
                          null,
                          node,
                          RuleJournalWindowBatch.MEMBERSHIP_BUDGET,
                          true
                      )
                : prepared.lookups().journalAggregate(node);
        batch.evaluatorPlanDigest();
        return new Evaluator(
            DurableJournalWindow.PROFILE,
            batch.subjectField,
            VclWindowAggregateKernel.MAX_INPUTS,
            batch.plan().windows().maximumFanout()
        );
    }

    private List<ResourcePin> resources(
        RuleStartCheckpoint checkpoint,
        List<com.voltcanary.vcl.VclCircleRevision> circles
    ) {
        var startPin = new ResourcePin(
            com.voltcanary.analytics.vcl.CompilationOwnerValidation.ResourceKind.RULE_START_CHECKPOINT,
            UUID.fromString(snapshot.document.spec().path("ruleId").textValue()),
            1,
            checkpoint.digest()
        );
        var resources = new ArrayList<ResourcePin>(
            List.of(snapshot.grantPin, snapshot.policyPin, startPin)
        );
        circles.forEach(circle ->
            resources.add(
                new ResourcePin(
                    com.voltcanary.analytics.vcl.CompilationOwnerValidation.ResourceKind.SPATIAL_FEATURE,
                    circle.id(),
                    circle.revision(),
                    circle.digest()
                )
            )
        );
        return resources;
    }

    private static List<com.voltcanary.analytics.vcl.CompilationOwnerValidation.DependencyCheck> checks(
        VclCompilation compilation,
        SourceCaptureSnapshot journal,
        RuleStartCheckpoint checkpoint
    ) {
        return compilation
            .dependencies()
            .stream()
            .map(dependency -> {
                boolean binding = dependency.kind() == VclMetadata.Resource.BINDING;
                return new com.voltcanary.analytics.vcl.CompilationOwnerValidation.DependencyCheck(
                    dependency,
                    true,
                    true,
                    binding
                        ? com.voltcanary.analytics.vcl.CompilationOwnerValidation.IndexReadiness.NOT_REQUIRED
                        : com.voltcanary.analytics.vcl.CompilationOwnerValidation.IndexReadiness.READY,
                    binding ? journal.cutDigest() : checkpoint.digest()
                );
            })
            .toList();
    }
}

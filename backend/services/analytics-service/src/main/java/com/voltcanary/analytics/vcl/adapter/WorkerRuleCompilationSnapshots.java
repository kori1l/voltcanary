package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.VclTimingPlan;
import com.voltcanary.analytics.vcl.VclWindowPlan;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclSourceCoverage;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Entry point of the worker to the reviewed rules of its deployments under machine authority.
 */
public final class WorkerRuleCompilationSnapshots {

    private final JdbcRuleDeployments deployments;
    final WorkerSourceCaptureSnapshots captures;
    private final WorkerReviewedInputs inputs;
    final WorkerCircleReads circles;
    final WorkerStartCheckpoints checkpoints;

    public WorkerRuleCompilationSnapshots(
        JdbcRuleDeployments deployments,
        WorkerSourceCaptureSnapshots captures,
        WorkerGrantReads grants,
        WorkerPolicyReads policies
    ) {
        this(deployments, captures, grants, policies, null, null);
    }

    WorkerRuleCompilationSnapshots(
        JdbcRuleDeployments deployments,
        WorkerSourceCaptureSnapshots captures,
        WorkerGrantReads grants,
        WorkerPolicyReads policies,
        WorkerCircleReads circles,
        WorkerStartCheckpoints checkpoints
    ) {
        this.deployments = deployments;
        this.captures = captures;
        this.inputs = new WorkerReviewedInputs(deployments, captures, grants, policies);
        this.circles = circles;
        this.checkpoints = checkpoints;
    }

    List<RuleDeployment> openingCandidates(int limit, int offset) {
        return deployments.journalPage(limit, offset);
    }

    void openPage(
        RuleDeployment candidate,
        JdbcKeyedStateStore store,
        VclCompiler compiler,
        UUID holder
    ) {
        new WorkerObservationOpening(this, store, compiler, holder).openPage(candidate);
    }

    public DurableJournalWindow restoreWindow(
        RuleDeployment candidate,
        KeyedStateStore store,
        KeyedStateStore.Key key,
        String pins,
        VclCompiler compiler
    ) {
        return new WorkerWindowRestoration(this, deployments, captures, inputs).restore(
            candidate,
            store,
            key,
            pins,
            compiler
        );
    }

    ReviewedInput reviewedInput(RuleDeployment active) {
        return inputs.read(active);
    }

    void finishIntervalWindow(
        RuleDeployment candidate,
        JdbcKeyedStateStore store,
        KeyedStateStore.DueTimer due,
        VclCompiler compiler,
        UUID holder
    ) {
        new WorkerIntervalFinalization(this).finishIntervalWindow(
            candidate,
            store,
            due,
            compiler,
            holder
        );
    }

    RuleCompilationSnapshots.PreparedStart windowReferences(
        RuleDeployment active,
        VclCompiler compiler
    ) {
        if (checkpoints == null) {
            throw new VclException("INTERVAL_REFERENCE_CHANGED", "");
        }
        return checkpoints.restoreWindowReferences(active, compiler);
    }

    void timeoutSession(
        RuleDeployment candidate,
        JdbcKeyedStateStore store,
        KeyedStateStore.DueTimer due,
        VclCompiler compiler,
        UUID holder
    ) {
        new WorkerSessionFinalization(this).timeoutSession(candidate, store, due, compiler, holder);
    }

    void finishSessionAbsence(
        RuleDeployment candidate,
        JdbcKeyedStateStore store,
        KeyedStateStore.DueTimer due,
        VclCompiler compiler,
        UUID holder
    ) {
        new WorkerSessionFinalization(this).finishSessionAbsence(
            candidate,
            store,
            due,
            compiler,
            holder
        );
    }

    static boolean sourceIdle(
        JdbcKeyedStateStore store,
        SourceCaptureSnapshot journal,
        VclTimingPlan timing
    ) {
        return WorkerSessionFinalization.sourceIdle(store, journal, timing);
    }

    static void recheckCoverage(
        SourceCaptureSnapshot journal,
        VclSourceCoverage proof,
        String error
    ) {
        WorkerSessionFinalization.recheckCoverage(journal, proof, error);
    }

    record SustainedFinalization(
        VclWindowPlan.Window window,
        VclSourceCoverage proof,
        String inputDigest,
        boolean confirmed,
        boolean retraction,
        UUID binding,
        long revision,
        DurableJournalWindow.AlertIntent intent,
        SourceCaptureSnapshot journal
    ) {}

    void finishSustained(
        RuleDeployment candidate,
        JdbcKeyedStateStore store,
        JdbcKeyedStateStore.PendingSustained pending,
        VclCompiler compiler,
        UUID holder
    ) {
        new WorkerSustainedFinalization(this).finishSustained(
            candidate,
            store,
            pending,
            compiler,
            holder
        );
    }

    Optional<SustainedFinalization> finalizeSustained(
        RuleDeployment candidate,
        JdbcKeyedStateStore store,
        KeyedStateStore.Key key,
        KeyedStateStore.Output measure,
        VclCompiler compiler
    ) {
        return new WorkerSustainedFinalization(this).finalizeSustained(
            candidate,
            store,
            key,
            measure,
            compiler
        );
    }

    static Optional<SustainedFinalization> idleSustained(
        JdbcKeyedStateStore store,
        SourceCaptureSnapshot journal,
        VclTimingPlan timing,
        VclWindowPlan.Window window,
        UUID binding,
        long revision,
        boolean retraction
    ) {
        return WorkerSustainedFinalization.idleSustained(
            store,
            journal,
            timing,
            window,
            binding,
            revision,
            retraction
        );
    }

    WorkerCircleReads circles() {
        if (circles == null) {
            throw new VclException("WORKER_SPATIAL_OWNER_UNAVAILABLE", "");
        }
        return circles;
    }

    RuleDeployment current(RuleDeployment expected) {
        var current = deployments
            .find(expected.account(), expected.epoch())
            .orElseThrow(() -> new VclException("DEPLOYMENT_UNAVAILABLE", ""));
        if (!expected.equals(current) || !current.acceptsExistingWork()) {
            throw new VclException("DEPLOYMENT_CHANGED", "");
        }
        return current;
    }

    static UUID uuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (RuntimeException invalid) {
            throw new VclException("DEPLOYMENT_BUNDLE_CHANGED", "");
        }
    }
}

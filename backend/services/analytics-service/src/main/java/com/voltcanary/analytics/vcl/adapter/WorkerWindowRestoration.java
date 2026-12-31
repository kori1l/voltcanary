package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclDocument;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclGraphMethod;
import com.voltcanary.vcl.VclObservationReadiness;
import com.voltcanary.vcl.VclParser;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Rebuilds one direct-journal diagnostic window from its durable recipe. */
@RequiredArgsConstructor
final class WorkerWindowRestoration {

    private final WorkerRuleCompilationSnapshots ownerContext;
    private final JdbcRuleDeployments deployments;
    private final WorkerSourceCaptureSnapshots captures;
    private final WorkerReviewedInputs inputs;

    DurableJournalWindow restore(
        RuleDeployment candidate,
        KeyedStateStore store,
        KeyedStateStore.Key key,
        String pins,
        VclCompiler compiler
    ) {
        if (
            candidate == null ||
            store == null ||
            key == null ||
            pins == null ||
            compiler == null ||
            !candidate.account().equals(key.accountId()) ||
            !candidate.rule().equals(key.ruleId()) ||
            !candidate.epoch().equals(key.deploymentEpoch())
        ) {
            throw new VclException("WORKER_TARGET_INVALID", "");
        }
        var active = ownerContext.current(candidate);
        var compiled = deployments.bundle(active).json().path("compilation");
        var recipe = DurableJournalWindow.recipe(store.inspect(key, pins).state());
        var document = document(active, recipe, compiled);
        UUID policy = policy(recipe, compiled.path("graph"));
        var grant = inputs.grant(active);
        var evidence = inputs.evidence(active, policy);
        var target = new SourceBindingSnapshots.Target(recipe.binding(), recipe.schemaRevision());
        var journal = captures.capture(
            active.account(),
            active.epoch(),
            recipe.binding(),
            recipe.schemaRevision(),
            recipe.cut()
        );
        var snapshot = new RuleCompilationSnapshot(
            document,
            null,
            null,
            grant,
            evidence,
            List.of(target),
            List.of(),
            Map.of(target, journal)
        );
        var batch = snapshot
            .windows()
            .prepareJournalWindowBatch(
                compiler,
                recipe.nodeId(),
                recipe.membershipBudget(),
                active.start() != null
            );
        if (!(store instanceof JdbcKeyedStateStore jdbc)) {
            throw new VclException("WORKER_TRANSACTION_UNAVAILABLE", "");
        }
        var restored = batch.durable(
            store,
            active.epoch(),
            recipe.subject(),
            recipe.window(),
            recipe.coverageProof(),
            () -> ownerContext.current(active),
            (targetKey, lease, transition, watermark) ->
                jdbc.commitJournalWindow(
                    targetKey,
                    lease,
                    transition,
                    recipe.window().startInclusive(),
                    active,
                    watermark
                ),
            active.start() == null ? null : active.bundleDigest(),
            () ->
                captures.findCoverage(
                    active.account(),
                    active.epoch(),
                    recipe.binding(),
                    recipe.schemaRevision(),
                    journal.inputGeneration(),
                    recipe.window().startInclusive(),
                    batch.closeDueAt(recipe.window()),
                    VclObservationReadiness.checkpoint(journal.capturedHeadCheckpoint())
                )
        );
        if (!key.equals(restored.key()) || !pins.equals(restored.pinsDigest())) {
            throw new VclException("KEY_PINS_CHANGED", "");
        }
        ownerContext.current(active);
        return restored;
    }

    private static VclDocument document(
        RuleDeployment active,
        DurableJournalWindow.Recipe recipe,
        JsonNode compiled
    ) {
        VclDocument document = new VclParser().parse(recipe.document());
        if (
            document.kind() != VclDocument.Kind.RULE ||
            !recipe.document().equals(compiled.path("canonicalDocument").textValue()) ||
            !active.rule().toString().equals(document.spec().path("ruleId").textValue()) ||
            !active
                .grant()
                .toString()
                .equals(document.spec().path("executionGrantId").textValue()) ||
            !active.includesWindow(recipe.window().startInclusive()) ||
            recipe.membershipBudget() <= 0
        ) {
            throw new VclException("WINDOW_RECIPE_INVALID", "");
        }
        return document;
    }

    /** The recipe must name the only source of the graph; the graph names one policy. */
    private static UUID policy(DurableJournalWindow.Recipe recipe, JsonNode graph) {
        UUID policy = null;
        int sources = 0;
        for (var node : graph) {
            switch (VclGraphMethod.parse(node.path("method"), "")) {
                case READ_STREAM -> {
                    sources++;
                    if (
                        !recipe
                            .binding()
                            .toString()
                            .equals(node.at("/config/bindingId").textValue()) ||
                        recipe.schemaRevision() != node.at("/config/schemaRevision").longValue()
                    ) {
                        throw new VclException("WINDOW_RECIPE_INVALID", "");
                    }
                }
                case LOOKUP_ASOF -> throw new VclException("ASOF_SNAPSHOT_REQUIRED", "");
                case EMIT_ALERT -> {
                    var id = WorkerRuleCompilationSnapshots.uuid(
                        node.at("/config/evidencePolicyId").textValue()
                    );
                    if (policy != null && !policy.equals(id)) {
                        throw new VclException("WORKER_POLICY_NOT_PINNED", "");
                    }
                    policy = id;
                }
                default -> {
                }
            }
        }
        if (sources != 1 || policy == null) {
            throw new VclException("WINDOW_RECIPE_INVALID", "");
        }
        return policy;
    }
}

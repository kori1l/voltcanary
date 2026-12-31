package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclParser;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Reads the deployed bundle and its start cut, with the live grant and evidence policy. */
@RequiredArgsConstructor
final class WorkerReviewedInputs {

    private final JdbcRuleDeployments deployments;
    private final WorkerSourceCaptureSnapshots captures;
    private final WorkerGrantReads grants;
    private final WorkerPolicyReads policies;

    ReviewedInput read(RuleDeployment active) {
        if (active.start() == null) {
            throw new VclException("START_CHECKPOINT_UNAVAILABLE", "");
        }
        var bundle = deployments.bundle(active);
        var parser = new VclParser();
        var compiled = bundle.json().path("compilation");
        var document = parser.parse(compiled.path("canonicalDocument").textValue());
        var inputs = deployments.readStartRecipe(active.account(), active.epoch()).inputs();
        if (
            !active.start().checkpointDigest().equals(inputs.checkpointDigest()) ||
            inputs.cuts().size() != 1 ||
            !active.start().boundary().equals(inputs.boundary()) ||
            !inputs.documentDigest().equals(compiled.path("documentDigest").textValue())
        ) {
            throw new VclException("START_CHECKPOINT_CHANGED", "");
        }
        var target = inputs.cuts().keySet().iterator().next();
        var nodes = ReviewedRuleNodes.of(compiled.path("graph"));
        if (!nodes.windowed() && !inputs.references().isEmpty()) {
            throw new VclException(ReviewedRuleNodes.UNSUPPORTED, "");
        }
        var start = captures.capture(
            active.account(),
            active.epoch(),
            target.id(),
            target.revision(),
            inputs.cuts().get(target)
        );
        return new ReviewedInput(
            document,
            target,
            start,
            grant(active),
            evidence(active, nodes.policy()),
            nodes,
            !inputs.references().isEmpty()
        );
    }

    AutomationGrantSnapshot grant(RuleDeployment active) {
        return new AutomationGrantSnapshot(grants.read(active.account(), active.epoch()), () ->
            grants.read(active.account(), active.epoch())
        );
    }

    EvidencePolicySnapshot evidence(RuleDeployment active, UUID policy) {
        return new EvidencePolicySnapshot(
            policies.read(active.account(), active.epoch(), policy),
            () -> policies.read(active.account(), active.epoch(), policy)
        );
    }
}

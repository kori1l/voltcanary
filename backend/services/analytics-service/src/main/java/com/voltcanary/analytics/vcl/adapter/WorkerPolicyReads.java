package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.analytics.config.AnalyticsDownstreamProperties;
import com.voltcanary.analytics.vcl.CompilationOwnerValidation.ResourceKind;
import com.voltcanary.common.security.VclWorkerAssertion;
import com.voltcanary.common.security.VclWorkerOperation;
import com.voltcanary.common.security.VclWorkerRequestMethod;
import com.voltcanary.common.web.ConfigurableOwnerReads;
import com.voltcanary.common.web.VclWorkerIdentityProperties;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclEvidencePolicyDescription;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclGraphMethod;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Renews a graph-declared evidence policy against its sealed revision and current grant. */
@Component
public final class WorkerPolicyReads {

    private static final Duration OWNER_REQUEST_TIMEOUT = Duration.ofSeconds(20);

    private final JdbcRuleDeployments deployments;
    private final ConfigurableOwnerReads reads;
    private final VclWorkerAssertion signer;
    private final WorkerGrantReads grants;
    private final Clock clock;

    public WorkerPolicyReads(
        JdbcRuleDeployments deployments,
        RestClient.Builder builder,
        AnalyticsDownstreamProperties properties,
        VclWorkerIdentityProperties identity,
        WorkerGrantReads grants,
        Clock clock
    ) {
        this.clock = clock;
        this.deployments = deployments;
        var target = properties.getAlertService();
        reads = new ConfigurableOwnerReads(builder, target.getBaseUrl(), target.getTimeout());
        signer = identity.forAudience("alert-service");
        this.grants = grants;
    }

    public VclEvidencePolicyDescription read(UUID account, UUID epoch, UUID policy) {
        if (signer == null) {
            throw new VclException("WORKER_IDENTITY_UNAVAILABLE", "");
        }
        if (account == null || epoch == null || policy == null) {
            throw new VclException("WORKER_TARGET_INVALID", "");
        }
        var active = deployments
            .find(account, epoch)
            .orElseThrow(() -> new VclException("DEPLOYMENT_UNAVAILABLE", ""));
        if (!active.permitsOwnerInspection()) {
            throw new VclException("DEPLOYMENT_INACTIVE", "");
        }
        var bundle = deployments.bundle(active);
        var root = bundle.json();
        String expected = pinnedDigest(root, policy);
        var grant = grants.read(account, epoch);
        var path = "/internal/vcl/evidence-policies/" + policy + "?revision=1";
        var assertion = signer.sign(
            new VclWorkerAssertion.Scope(
                active.actor(),
                account,
                active.rule(),
                epoch,
                active.grant(),
                policy,
                VclWorkerOperation.EVIDENCE_POLICY,
                VclWorkerAssertion.requestDigest(VclWorkerRequestMethod.GET, path, new byte[0])
            ),
            VclWorkerAssertion.DEFAULT_LIFETIME_SECONDS
        );
        long deadline = System.nanoTime() + OWNER_REQUEST_TIMEOUT.toNanos();
        VclEvidencePolicyDescription result;
        try {
            result = VclEvidencePolicyDescription.parse(
                reads.workerEvidencePolicy(assertion, policy, deadline)
            );
        } catch (ConfigurableOwnerReads.Failure failure) {
            throw new VclException(failure.code().name(), "");
        }
        if (
            !policy.equals(result.id()) ||
            !account.equals(result.accountId()) ||
            !active.actor().equals(result.actorId()) ||
            !active.rule().equals(result.ruleId()) ||
            !active.grant().equals(result.grantId()) ||
            !grant.epoch().equals(result.grantEpoch()) ||
            !grant.definitionDigest().equals(result.grantDefinitionDigest()) ||
            !result.usable() ||
            !"ACTIVE".equals(result.status()) ||
            !clock.instant().isBefore(result.expiresAt())
        ) {
            throw new VclException("EVIDENCE_POLICY_INACTIVE", "");
        }
        if (!expected.equals(digest(result))) {
            throw new VclException("EVIDENCE_POLICY_CHANGED", "");
        }
        if (
            !active.equals(
                deployments
                    .find(account, epoch)
                    .orElseThrow(() -> new VclException("DEPLOYMENT_UNAVAILABLE", ""))
            )
        ) {
            throw new VclException("DEPLOYMENT_CHANGED", "");
        }
        grants.read(account, epoch);
        return result;
    }

    /** The digest that the deployed bundle pins for a policy that one of its operators declares. */
    private static String pinnedDigest(JsonNode root, UUID policy) {
        boolean declared = false;
        for (var node : root.at("/compilation/graph")) {
            if (
                VclGraphMethod.EMIT_ALERT.matches(node.path("method")) &&
                policy.toString().equals(node.at("/config/evidencePolicyId").textValue())
            ) {
                declared = true;
            }
        }
        if (!declared) {
            throw new VclException("WORKER_POLICY_NOT_PINNED", "");
        }
        String expected = null;
        for (var pin : root.at("/ownerValidation/execution/resourceRevisions")) {
            if (
                ResourceKind.EVIDENCE_POLICY.matches(pin.path("kind")) &&
                policy.toString().equals(pin.path("id").textValue()) &&
                pin.path("revision").longValue() == 1
            ) {
                expected = pin.path("snapshotDigest").textValue();
            }
        }
        if (expected == null || !expected.matches("[0-9a-f]{64}")) {
            throw new VclException("DEPLOYMENT_BUNDLE_CHANGED", "");
        }
        return expected;
    }

    private static String digest(VclEvidencePolicyDescription result) {
        return VclCanonical.sha256(
            "EVIDENCE_POLICY/1:" +
                result.id() +
                ":" +
                result.accountId() +
                ":" +
                result.actorId() +
                ":" +
                result.ruleId() +
                ":" +
                result.grantId() +
                ":" +
                result.grantEpoch() +
                ":" +
                result.grantDefinitionDigest() +
                ":" +
                result.expiresAt() +
                ":" +
                result.definitionDigest()
        );
    }
}

package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.analytics.vcl.CompilationBundle;
import com.voltcanary.analytics.vcl.CompilationBundleStore;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclParser;
import java.util.Objects;
import java.util.UUID;

/** The stored bundles of deployments, checked against what each deployment was staged with. */
final class DeployedRuleBundles {

    private final CompilationBundleStore bundles;

    DeployedRuleBundles(CompilationBundleStore bundles) {
        this.bundles = Objects.requireNonNull(bundles);
    }

    record Identity(UUID rule, UUID grant) {}

    /** Admits a bundle only when exactly these bytes are stored. */
    Identity requireStored(CompilationBundle bundle) {
        var saved = bundles
            .find(bundle.accountId(), bundle.id())
            .orElseThrow(() -> invalid("DEPLOYMENT_BUNDLE_UNAVAILABLE"));
        require(
            saved.digest().equals(bundle.digest()) && saved.payload().equals(bundle.payload()),
            "DEPLOYMENT_BUNDLE_CHANGED"
        );
        return identity(bundle);
    }

    /** The stored bundle of a deployment, proven by the digest the deployment was staged with. */
    CompilationBundle bundle(RuleDeployment deployment) {
        var bundle = storedBundle(deployment);
        require(bundle.digest().equals(deployment.bundleDigest()), "DEPLOYMENT_BUNDLE_CHANGED");
        return bundle;
    }

    /** The caller compares the digest itself, together with the other inputs of the start. */
    CompilationBundle storedBundle(RuleDeployment deployment) {
        return bundles
            .find(deployment.account(), deployment.bundle())
            .orElseThrow(() -> invalid("DEPLOYMENT_BUNDLE_UNAVAILABLE"));
    }

    CompilationBundle verified(RuleDeployment deployment) {
        var bundle = bundle(deployment);
        var identity = identity(bundle);
        require(
            identity.rule().equals(deployment.rule()) &&
                identity.grant().equals(deployment.grant()),
            "DEPLOYMENT_BUNDLE_CHANGED"
        );
        return bundle;
    }

    private static Identity identity(CompilationBundle bundle) {
        try {
            JsonNode document = bundle.json().path("compilation").path("canonicalDocument");
            var parsed = new VclParser().parse(document.textValue());
            return new Identity(
                UUID.fromString(parsed.spec().path("ruleId").textValue()),
                UUID.fromString(parsed.spec().path("executionGrantId").textValue())
            );
        } catch (RuntimeException error) {
            throw invalid("DEPLOYMENT_BUNDLE_CHANGED");
        }
    }

    private static void require(boolean valid, String code) {
        if (!valid) {
            throw invalid(code);
        }
    }

    private static VclException invalid(String code) {
        return new VclException(code, "");
    }
}

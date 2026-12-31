package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.KeyedStateStore.State;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclType;

/** Proposes the alert of a finalized window; the alert owner decides about it. */
record JournalWindowAlert(
    JournalWindowIdentity identity,
    DurableJournalWindow.Recipe recipe,
    DurableJournalWindow.AlertIntent intent
) {
    private static final String PROFILE = "VCL_WINDOW_ALERT_PROPOSAL/2";

    KeyedStateStore.Output proposal(State measure, JsonNode coveragePin) {
        var key = identity.key();
        var window = recipe.window();
        String occurrence = VclCanonical.sha256(
            String.join(
                "\n",
                "RULE_WINDOW_OCCURRENCE/1",
                window.startInclusive().toString(),
                window.endExclusive().toString()
            )
        );
        String dedup = VclCanonical.sha256(
            String.join(
                "\n",
                "RULE_SUBJECT_OCCURRENCE/1",
                key.ruleId().toString(),
                key.subjectDigest(),
                occurrence
            )
        );
        var payload = JsonNodeFactory.instance
            .objectNode()
            .put("profile", PROFILE)
            .put("account", key.accountId().toString())
            .put("rule", key.ruleId().toString())
            .put("epoch", key.deploymentEpoch().toString())
            .put("bundleDigest", intent.bundleDigest())
            .put("grant", intent.grant().toString())
            .put("grantEpoch", Long.toString(intent.grantEpoch()))
            .put("grantDigest", intent.grantDigest())
            .put("policy", intent.policy().toString())
            .put("policyDigest", intent.policyDigest())
            .put("severity", intent.severity())
            .put("dedup", dedup)
            .put("subjectDigest", key.subjectDigest())
            .put("occurrenceDigest", occurrence)
            .put("windowStart", window.startInclusive().toString())
            .put("windowEnd", window.endExclusive().toString())
            .put("binding", recipe.binding().toString())
            .put("schemaRevision", Long.toString(recipe.schemaRevision()))
            .put("snapshot", coveragePin.path("snapshot").textValue())
            .put("generation", coveragePin.path("generation").textValue())
            .put("measure", identity.measure().toString())
            .put("measureDigest", measure.digest())
            .put("coverageProof", coveragePin.path("proof").textValue())
            .put("coverageDigest", coveragePin.path("digest").textValue())
            .put("coverageProofDigest", coveragePin.path("eventTimeDigest").textValue());
        return new KeyedStateStore.Output(
            identity.alertProposal(),
            KeyedStateStore.OutputKind.ALERT_PROPOSAL,
            null,
            State.parse(VclCanonical.encode(payload))
        );
    }

    static boolean raises(JsonNode result) {
        var verdict = result.at("/decision/literal");
        return (
            ScalarValue.Status.OK.matches(result.at("/decision/status")) &&
            ScalarValue.hasType(verdict, VclType.Kind.BOOLEAN) &&
            verdict.path("value").isBoolean() &&
            verdict.path("value").booleanValue()
        );
    }
}

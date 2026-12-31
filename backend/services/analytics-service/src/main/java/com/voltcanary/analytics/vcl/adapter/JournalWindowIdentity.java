package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.vcl.VclCanonical;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** The key, pins and record identities that one durable journal window keeps for its lifetime. */
record JournalWindowIdentity(KeyedStateStore.Key key, String pins) {
    /** The digests of the prepared rule that the pins of a window cover. */
    record RulePins(String plan, String timing, String graph, String progressScope) {}

    static JournalWindowIdentity of(
        UUID account,
        UUID rule,
        UUID executionEpoch,
        DurableJournalWindow.Recipe recipe,
        RulePins rulePins,
        boolean finalizing
    ) {
        var window = recipe.window();
        // An automatically opened window keeps the same identity as the input head grows.
        String identityScope =
            finalizing && recipe.coverageProof() == null
                ? rulePins.progressScope()
                : rulePins.graph() + "\n" + rulePins.plan();
        var key = new KeyedStateStore.Key(
            account,
            rule,
            executionEpoch,
            VclCanonical.sha256(recipe.subject()),
            VclCanonical.sha256(
                DurableJournalWindow.PROFILE +
                    "\n" +
                    identityScope +
                    "\n" +
                    window.startInclusive() +
                    "\n" +
                    window.endExclusive()
            )
        );
        String pins = VclCanonical.sha256(
            DurableJournalWindow.PROFILE +
                "\n" +
                key.digest() +
                "\n" +
                recipe.cut().digest() +
                "\n" +
                rulePins.timing() +
                "\n" +
                rulePins.graph() +
                "\n" +
                recipe.coverageProof()
        );
        return new JournalWindowIdentity(key, pins);
    }

    UUID batch() {
        return identity("batch");
    }

    UUID timer() {
        return identity("timer");
    }

    UUID measure() {
        return identity("measure");
    }

    UUID alertProposal() {
        return identity("alert-proposal");
    }

    private UUID identity(String purpose) {
        return UUID.nameUUIDFromBytes((pins + "\n" + purpose).getBytes(StandardCharsets.UTF_8));
    }
}

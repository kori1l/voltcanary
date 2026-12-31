package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.analytics.vcl.RuleStartCheckpoint;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Exact source-cut checkpoint construction and replay verification. */
final class RuleSourceStartCheckpoints {

    private static final int NANOS_PER_MICRO = 1_000;

    private final Map<SourceBindingSnapshots.Target, SourceCaptureSnapshot> journals;
    private final String scope;
    private final String documentDigest;
    private final Runnable reauthorize;

    RuleSourceStartCheckpoints(
        Map<SourceBindingSnapshots.Target, SourceCaptureSnapshot> journals,
        String scope,
        String documentDigest,
        Runnable reauthorize
    ) {
        this.journals = Map.copyOf(journals);
        this.scope = scope;
        this.documentDigest = documentDigest;
        this.reauthorize = reauthorize;
    }

    /** Build the source part of a start checkpoint from the exact journal cuts. */
    RuleStartCheckpoint.SourceCut prepare(
        Instant from,
        Instant boundary,
        List<RuleStartCheckpoint.SourceProof> proofs
    ) {
        if (
            from == null ||
            boundary == null ||
            !from.isBefore(boundary) ||
            from.getNano() % NANOS_PER_MICRO != 0 ||
            boundary.getNano() % NANOS_PER_MICRO != 0 ||
            journals.isEmpty() ||
            proofs == null ||
            proofs.size() != journals.size()
        ) {
            throw new VclException("SOURCE_START_CHECKPOINT_INVALID", "");
        }
        var selections = selections(proofs);
        reauthorize.run();
        var entries = journals
            .entrySet()
            .stream()
            .sorted(
                Map.Entry.comparingByKey(
                    Comparator.comparing(SourceBindingSnapshots.Target::id).thenComparingLong(
                        SourceBindingSnapshots.Target::revision
                    )
                )
            )
            .toList();
        var checkpoints = new ArrayList<RuleStartCheckpoint.CoveredSource>();
        var payload = JsonNodeFactory.instance
            .objectNode()
            .put("profile", "RULE_SOURCE_START/1")
            .put("scope", scope)
            .put("documentDigest", documentDigest)
            .put("from", from.toString())
            .put("boundary", boundary.toString());
        var sourcePins = payload.putArray("sources");
        for (var entry : entries) {
            var checkpoint = entry
                .getValue()
                .coveredCheckpoint(selections.get(entry.getKey()), from, boundary);
            checkpoints.add(checkpoint);
            describe(sourcePins.addObject(), checkpoint);
        }
        reauthorize.run();
        return new RuleStartCheckpoint.SourceCut(
            from,
            boundary,
            checkpoints,
            VclCanonical.sha256(VclCanonical.encode(payload))
        );
    }

    /** Exactly one proof for every captured source. */
    private Map<SourceBindingSnapshots.Target, UUID> selections(
        List<RuleStartCheckpoint.SourceProof> proofs
    ) {
        var selections = new HashMap<SourceBindingSnapshots.Target, UUID>();
        for (var proof : proofs) {
            if (
                proof == null ||
                proof.binding() == null ||
                proof.proofId() == null ||
                selections.putIfAbsent(
                    new SourceBindingSnapshots.Target(proof.binding(), proof.schemaRevision()),
                    proof.proofId()
                ) != null
            ) {
                throw new VclException("SOURCE_START_CHECKPOINT_INVALID", "");
            }
        }
        if (!selections.keySet().equals(journals.keySet())) {
            throw new VclException("SOURCE_START_CHECKPOINT_INVALID", "");
        }
        return selections;
    }

    /** The pinned text of one source; its digest is stored, so the order of the fields is fixed. */
    private static void describe(ObjectNode pin, RuleStartCheckpoint.CoveredSource checkpoint) {
        var covered = checkpoint.proof();
        var evidence = covered.evidence();
        pin.put("binding", checkpoint.binding().toString())
            .put("revision", checkpoint.schemaRevision())
            .put("cut", checkpoint.cut().digest())
            .put("head", checkpoint.cut().head())
            .put("proof", covered.proofId().toString())
            .put("snapshot", covered.snapshotId().toString())
            .put("generation", covered.inputGeneration().toString())
            .put("requiredCheckpoint", covered.requiredCheckpoint())
            .put("producerEpoch", evidence.position().epoch().toString())
            .put("sequence", evidence.position().sequence())
            .put("coveredFrom", evidence.from().toString())
            .put("coveredUntil", evidence.until().toString());
        if (covered.acceptedAt() != null) {
            pin.put("acceptedAt", covered.acceptedAt().toString());
        }
        if (evidence.eventTimeBasis() != null) {
            pin.put("eventTimeBasis", evidence.eventTimeBasis().name());
        }
        if (!evidence.parts().isEmpty()) {
            var parts = pin.putArray("coverageParts");
            evidence.parts().forEach(id -> parts.add(id.toString()));
        }
    }

    void verify(RuleStartCheckpoint.SourceCut expected) {
        if (expected == null) {
            throw new VclException("SOURCE_START_CHECKPOINT_INVALID", "");
        }
        var proofs = expected
            .sources()
            .stream()
            .map(source ->
                new RuleStartCheckpoint.SourceProof(
                    source.binding(),
                    source.schemaRevision(),
                    source.proof().proofId()
                )
            )
            .toList();
        if (!expected.equals(prepare(expected.from(), expected.boundary(), proofs))) {
            throw new VclException("SOURCE_START_CHECKPOINT_CHANGED", "");
        }
    }
}

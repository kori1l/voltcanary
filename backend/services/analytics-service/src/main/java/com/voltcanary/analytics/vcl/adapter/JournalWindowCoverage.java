package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.analytics.vcl.VclTimingPlan;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclCaptureCoverageReason;
import com.voltcanary.vcl.VclMetadata;
import com.voltcanary.vcl.VclSourceCoverage;
import com.voltcanary.vcl.VclSourceCoverageStatus;
import com.voltcanary.vcl.VclSourceEventTimeBasis;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Writes the source coverage of a window and derives the watermark that it proves. */
@RequiredArgsConstructor
final class JournalWindowCoverage {

    private static final String WATERMARK_SCOPE = "RULE_JOURNAL_WATERMARK/1";
    private static final String UNQUALIFIED_TIME = "UNQUALIFIED";

    private final VclTimingPlan timing;
    private final String timingScope;
    private final String progressScope;
    private final UUID rule;
    private final DurableJournalWindow.Recipe recipe;

    static void describe(ObjectNode result, UUID selectedProof, VclSourceCoverage proof) {
        result
            .put(
                "coverage",
                (proof == null ? VclSourceCoverageStatus.UNKNOWN : proof.coverage()).name()
            )
            .put("coverageReason", reason(proof))
            .put("finalized", false);
        if (selectedProof != null) {
            result.put("coverageProof", selectedProof.toString());
        }
    }

    private static String reason(VclSourceCoverage proof) {
        if (proof == null) {
            return VclCaptureCoverageReason.PROOF_UNAVAILABLE.name();
        }
        return proof.reason() == null ? null : proof.reason().name();
    }

    /** Pins the evidence into the result; null when it does not move the event-time frontier. */
    JdbcJournalWatermarks.Candidate pin(
        ObjectNode result,
        VclSourceCoverage proof,
        boolean finalizing
    ) {
        var evidence = proof.evidence();
        var pin = pin(result, proof);
        var frontier = timing.watermark(progress(proof), timing.digest(), timingScope);
        var watermark = result
            .putObject("watermark")
            .put("status", frontier.status().name())
            .put("reason", frontier.reason());
        watermark.set("literal", frontier.literal());
        if (frontier.status() != ScalarValue.Status.OK) {
            return null;
        }
        String scope = watermarkScope(
            rule,
            progressScope,
            recipe.binding(),
            recipe.schemaRevision(),
            proof
        );
        return new JdbcJournalWatermarks.Candidate(
            scope,
            evidence.from(),
            evidence.until(),
            Instant.parse(frontier.literal().path("value").textValue()),
            pin.path("digest").textValue(),
            finalizing ? recipe.window() : null
        );
    }

    private ObjectNode pin(ObjectNode result, VclSourceCoverage proof) {
        var evidence = proof.evidence();
        var pin = result
            .putObject("coveragePin")
            .put("binding", recipe.binding().toString())
            .put("schemaRevision", Long.toString(recipe.schemaRevision()))
            .put("cutDigest", recipe.cut().digest())
            .put("snapshot", proof.snapshotId().toString())
            .put("generation", proof.inputGeneration().toString())
            .put("proof", proof.proofId().toString())
            .put("requiredCheckpoint", proof.requiredCheckpoint())
            .put("producerEpoch", evidence.position().epoch().toString())
            .put("sequence", evidence.position().sequence())
            .put("from", evidence.from().toString())
            .put("until", evidence.until().toString());
        if (proof.acceptedAt() != null) {
            pin.put("acceptedAt", proof.acceptedAt().toString());
        }
        if (evidence.eventTimeBasis() != null) {
            pin.put("eventTimeBasis", evidence.eventTimeBasis().name());
        }
        if (!evidence.parts().isEmpty()) {
            var parts = pin.putArray("coverageParts");
            evidence.parts().forEach(id -> parts.add(id.toString()));
        }
        pin.put("digest", VclCanonical.sha256(VclCanonical.encode(pin)));
        return pin;
    }

    private List<VclTimingPlan.Progress> progress(VclSourceCoverage proof) {
        var evidence = proof.evidence();
        return timing
            .requiredInputs()
            .stream()
            .map(input -> {
                boolean coveredInput =
                    input.kind() == VclMetadata.Resource.BINDING &&
                    input.id().equals(recipe.binding()) &&
                    input.revision() == recipe.schemaRevision() &&
                    proof.acceptedAt() != null;
                return new VclTimingPlan.Progress(
                    input,
                    coveredInput ? evidence.until() : null,
                    coveredInput ? proof.acceptedAt() : null
                );
            })
            .toList();
    }

    static String watermarkScope(
        UUID rule,
        String progressScope,
        UUID binding,
        long schemaRevision,
        VclSourceCoverage proof
    ) {
        return VclCanonical.sha256(
            String.join(
                "\n",
                WATERMARK_SCOPE,
                rule.toString(),
                progressScope,
                binding.toString(),
                Long.toString(schemaRevision),
                proof.snapshotId().toString(),
                proof.inputGeneration().toString(),
                proof.evidence().position().epoch().toString(),
                proof.qualifiesEventTime()
                    ? VclSourceEventTimeBasis.SOURCE_EVENT_TIME_V1.name()
                    : UNQUALIFIED_TIME
            )
        );
    }
}

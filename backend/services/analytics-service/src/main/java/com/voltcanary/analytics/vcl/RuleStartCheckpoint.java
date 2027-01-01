package com.voltcanary.analytics.vcl;

import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclSourceCoverage;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The exact inputs a deployment starts from: source cuts, coverage proofs and reference pins. */
public record RuleStartCheckpoint(
    SourceCut source,
    Map<String, ReferencePin> references,
    String documentDigest,
    String compilationDigest,
    String digest
) {
    public RuleStartCheckpoint {
        references = Map.copyOf(references);
    }

    public void verifyBundleInputs(CompilationBundle bundle) {
        var generations = new LinkedHashMap<UUID, UUID>();
        for (var input : source.sources()) {
            if (generations.putIfAbsent(input.binding(), input.proof().inputGeneration()) != null) {
                throw new VclException("BUNDLE_START_INPUTS_CHANGED", "");
            }
        }
        bundle.verifyStartInputs(source.boundary(), generations);
        bundle.verifyStartCheckpoint(digest);
    }

    public record SourceProof(UUID binding, long schemaRevision, UUID proofId) {}

    public record SourceCut(
        Instant from,
        Instant boundary,
        List<CoveredSource> sources,
        String digest
    ) {
        public SourceCut {
            sources = List.copyOf(sources);
        }
    }

    public record ReferencePin(String canonicalQuery, UUID intervalField, String manifestDigest) {}

    public record CoveredSource(
        UUID binding,
        long schemaRevision,
        JournalCut cut,
        VclSourceCoverage proof
    ) {}

    public record JournalCut(String head, String digest) {}
}

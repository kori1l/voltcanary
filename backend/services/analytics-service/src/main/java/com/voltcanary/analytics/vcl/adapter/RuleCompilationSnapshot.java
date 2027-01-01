package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.analytics.vcl.CompilationBundle;
import com.voltcanary.analytics.vcl.CompilationOwnerValidation.ResourcePin;
import com.voltcanary.analytics.vcl.RuleStartCheckpoint;
import com.voltcanary.analytics.vcl.ScalarDecimalPolicy;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclCompilation;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclDocument;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclJournalCoverage;
import com.voltcanary.vcl.VclJournalTimeProvenance;
import com.voltcanary.vcl.VclObservationPage;
import com.voltcanary.vcl.VclParser;
import com.voltcanary.vcl.VclSourceCoverage;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Document-bound static metadata composition, deliberately distinct from OWNER_VALIDATED_IR. */
public final class RuleCompilationSnapshot {

    static final VclParser PARSER = new VclParser();
    static final long MAX_RETAINED_WINDOW_BYTES = 8L * 1024 * 1024;
    final VclDocument document;
    final SourceBindingSnapshot bindings;
    final Map<SourceBindingSnapshots.Target, SourceCaptureSnapshot> journals;
    final NativeDatasetSnapshot datasets;
    final AutomationGrantSnapshot grant;
    final EvidencePolicySnapshot policy;
    final List<SourceBindingSnapshots.Target> bindingTargets;
    final List<NativeDatasetSnapshots.Target> datasetTargets;
    final ResourcePin grantPin;
    final ResourcePin policyPin;
    final String ownerScope;
    final String scope;

    RuleCompilationSnapshot(
        VclDocument document,
        SourceBindingSnapshot bindings,
        NativeDatasetSnapshot datasets,
        AutomationGrantSnapshot grant,
        EvidencePolicySnapshot policy,
        List<SourceBindingSnapshots.Target> bindingTargets,
        List<NativeDatasetSnapshots.Target> datasetTargets,
        Map<SourceBindingSnapshots.Target, SourceCaptureSnapshot> journals
    ) {
        this.document = document;
        this.bindings = bindings;
        this.journals = Map.copyOf(journals);
        this.datasets = datasets;
        this.grant = grant;
        this.policy = policy;
        this.bindingTargets = List.copyOf(bindingTargets);
        this.datasetTargets = List.copyOf(datasetTargets);
        grantPin = grant.pin();
        policyPin = policy.pin();
        ownerScope = journals.isEmpty()
            ? bindings.accessScopeDigest()
            : journals.values().iterator().next().accessScopeDigest();
        String ownerPins =
            ownerScope + "\n" + grantPin.snapshotDigest() + "\n" + policyPin.snapshotDigest();
        scope = VclCanonical.sha256(
            journals.isEmpty()
                ? "RULE_STATIC_OWNERS/1\n" + ownerPins
                : "RULE_JOURNAL_OWNERS/1\n" +
                      ownerPins +
                      "\n" +
                      String.join(
                          "\n",
                          journals
                              .values()
                              .stream()
                              .map(SourceCaptureSnapshot::cutDigest)
                              .sorted()
                              .toList()
                      )
        );
        reauthorize();
    }

    /**
     * The compiler sees the same closed schema/registry as other consumers, backed by real owner
     * APIs.
     */
    public VclCompilation compile(VclCompiler compiler) {
        var compilation = compiler.compile(document, metadata());
        reauthorize();
        return compilation;
    }

    RuleOwnerMetadata metadata() {
        return new RuleOwnerMetadata(this, Set.of(), scope);
    }

    ScalarDecimalPolicy decimalPolicy() {
        var decimal = document.spec().path("decimalPolicy");
        return new ScalarDecimalPolicy(
            decimal.path("precision").intValue(),
            decimal.path("scale").intValue(),
            ScalarDecimalPolicy.Rounding.valueOf(decimal.path("rounding").textValue())
        );
    }

    RuleWindowPreparation windows() {
        return new RuleWindowPreparation(this);
    }

    RuleIntervalPreparation intervals() {
        return new RuleIntervalPreparation(this);
    }

    IntervalWindowStaging staging() {
        return new IntervalWindowStaging(this);
    }

    RuleSessionPreparation sessions() {
        return new RuleSessionPreparation(this);
    }

    RuleSustainedPreparation sustained() {
        return new RuleSustainedPreparation(this);
    }

    public VclSourceCoverage coverage(
        UUID binding,
        long revision,
        UUID proof,
        Instant from,
        Instant until
    ) {
        var journal = journals.get(new SourceBindingSnapshots.Target(binding, revision));
        if (journal == null) {
            throw new VclException("SOURCE_CAPTURE_UNAVAILABLE", "");
        }
        metadata()
            .binding(binding, revision)
            .orElseThrow(() -> new VclException("SOURCE_BINDING_UNAVAILABLE", ""));
        var result = journal.coverage(proof, from, until);
        reauthorize();
        return result;
    }

    private RuleSourceStartCheckpoints sourceStartCheckpoints() {
        return new RuleSourceStartCheckpoints(
            journals,
            scope,
            VclCanonical.sha256(VclCanonical.encode(document.json())),
            this::reauthorize
        );
    }

    public RuleStartCheckpoint.SourceCut sourceStartCheckpoint(
        Instant from,
        Instant boundary,
        List<RuleStartCheckpoint.SourceProof> proofs
    ) {
        return sourceStartCheckpoints().prepare(from, boundary, proofs);
    }

    public void verifySourceStartCheckpoint(RuleStartCheckpoint.SourceCut expected) {
        sourceStartCheckpoints().verify(expected);
    }

    void verifyCompilationStart(RuleCompilationSnapshots.PreparedStart prepared) {
        verifySourceStartCheckpoint(prepared.checkpoint().source());
        if (prepared.lookups() != null) {
            prepared.lookups().verifyManifests();
        }
    }

    public record LookupSelection(VclDocument query, UUID intervalField) {}

    record LookupPin(LookupSelection selection, JsonNode manifest) {}

    record CorrectionCatchup(UUID generation, long scannedHead, long lastRelevant) {}

    static long referenceReadDeadline() {
        return System.nanoTime() + Duration.ofSeconds(20).toNanos();
    }

    /**
     * Compile a bounded historical rule read with an owner-verified sealed query for each lookup
     * node.
     */
    RulePreparedLookups prepareLookups(
        VclCompiler compiler,
        NativeAsOfOwner owner,
        String authorization,
        Map<String, LookupSelection> selections
    ) {
        return prepareLookups(compiler, owner, owner.user(authorization), selections);
    }

    RulePreparedLookups prepareLookups(
        VclCompiler compiler,
        NativeAsOfOwner owner,
        NativeAsOfOwner.Transport transport,
        Map<String, LookupSelection> selections
    ) {
        var prepared = new RuleLookupPreparation(
            document,
            grant,
            datasets,
            scope,
            ownerScope,
            this::reauthorize,
            () -> reauthorize(true),
            (preparedDatasets, lookupScope) ->
                new RuleOwnerMetadata(this, preparedDatasets, lookupScope)
        ).prepare(compiler, owner, transport, selections);
        return new RulePreparedLookups(
            this,
            prepared.compilation(),
            prepared.pins(),
            owner,
            transport
        );
    }

    /**
     * Verify static types and exact grants before checking the source owner's runtime readiness.
     */
    public VclCompilation compileWithReadySources(VclCompiler compiler) {
        var compilation = compile(compiler);
        if (journals.isEmpty()) {
            throw new VclException("SOURCE_CAPTURE_UNAVAILABLE", "");
        }
        for (var journal : journals.values()) {
            journal.requireRuntimeReady();
        }
        reauthorize();
        return compilation;
    }

    /** Diagnostic arithmetic with explicitly unknown upstream coverage and finalization. */
    public record WindowPreview(String inputDigest, ScalarValue localValue) {
        public VclJournalCoverage upstreamCoverage() {
            return VclJournalCoverage.UNKNOWN;
        }

        public VclJournalTimeProvenance eventTimeProvenance() {
            return VclJournalTimeProvenance.UNQUALIFIED;
        }

        public boolean finalized() {
            return false;
        }
    }

    /** Locally complete journal pages. Upstream coverage remains the page owner's UNKNOWN. */
    public record RetainedWindowInput(
        String cutDigest,
        String inputDigest,
        List<VclObservationPage> pages,
        int observationCount,
        long encodedBytes
    ) {
        public RetainedWindowInput {
            pages = List.copyOf(pages);
        }
    }

    String sessionScope() {
        return scope;
    }

    public void reauthorize() {
        reauthorize(false);
    }

    void verifyBundleOwners(CompilationBundle bundle) {
        reauthorize();
        bundle.verifyReviewedOwnerPins(grantPin, policyPin);
    }

    void reauthorize(boolean sealedLookups) {
        if (
            (bindings != null && !ownerScope.equals(bindings.accessScopeDigest())) ||
            (!sealedLookups && datasets != null && !ownerScope.equals(datasets.accessScopeDigest()))
        ) {
            throw new VclException("ACCESS_SCOPE_CHANGED", "");
        }
        if (sealedLookups && datasets != null) {
            datasets.reauthorizeSealedSchema();
        }
        for (var journal : journals.values()) {
            if (!ownerScope.equals(journal.accessScopeDigest())) {
                throw new VclException("ACCESS_SCOPE_CHANGED", "");
            }
        }
        if (!grantPin.equals(grant.pin())) {
            throw new VclException("AUTOMATION_GRANT_CHANGED", "");
        }
        if (!policyPin.equals(policy.pin())) {
            throw new VclException("EVIDENCE_POLICY_CHANGED", "");
        }
    }

    @Override
    public String toString() {
        return "RuleCompilationSnapshot[stage=STATIC_TYPED_IR]";
    }
}

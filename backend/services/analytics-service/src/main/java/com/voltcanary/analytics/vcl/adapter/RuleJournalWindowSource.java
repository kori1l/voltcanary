package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.VclWindowPlan;
import com.voltcanary.analytics.vcl.adapter.RuleCompilationSnapshot.WindowPreview;
import com.voltcanary.vcl.VclSourceCoverage;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;

/** Serves one durable window from the batch that its rule prepared. */
@RequiredArgsConstructor
final class RuleJournalWindowSource implements JournalWindowSource {

    private final RuleJournalWindowBatch batch;
    private final String subject;
    private final VclWindowPlan.Window window;
    private final boolean finalizing;
    private final Supplier<UUID> proofs;
    private final Runnable deploymentCheck;
    private final Commit transaction;

    @Override
    public WindowPreview preview(long byteBudget) {
        return batch.preview(subject, window, byteBudget, finalizing);
    }

    @Override
    public UUID discoverProof() {
        return proofs.get();
    }

    @Override
    public VclSourceCoverage coverage(UUID proof) {
        return batch.journal.coverage(
            proof,
            window.startInclusive(),
            window.endExclusive(),
            finalizing
        );
    }

    @Override
    public FinalInput finalInput(VclSourceCoverage proof) {
        var finalCut = batch.journal.forFinalization(proof);
        var retained = batch.reduction.read(
            finalCut,
            RuleCompilationSnapshot.MAX_RETAINED_WINDOW_BYTES,
            window
        );
        var value = batch.reduction.reduce(
            retained,
            RuleJournalWindowBatch.textSubject(subject),
            window,
            false
        );
        return new FinalInput(finalCut.cut(), retained.inputDigest(), value.localValue());
    }

    @Override
    public void authorize() {
        batch.snapshot.reauthorize();
        deploymentCheck.run();
    }

    @Override
    public KeyedStateStore.Receipt commit(
        KeyedStateStore.Key key,
        KeyedStateStore.Lease lease,
        KeyedStateStore.Transition transition,
        JdbcJournalWatermarks.Candidate watermark
    ) {
        return transaction.apply(key, lease, transition, watermark);
    }
}

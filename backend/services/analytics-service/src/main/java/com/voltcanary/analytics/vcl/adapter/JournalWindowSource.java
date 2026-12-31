package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.RuleStartCheckpoint;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.analytics.vcl.adapter.RuleCompilationSnapshot.WindowPreview;
import com.voltcanary.vcl.VclSourceCoverage;
import java.util.UUID;

/** What a durable window asks of the prepared rule and of the transaction that stores its state. */
interface JournalWindowSource {
    @FunctionalInterface
    interface Commit {
        KeyedStateStore.Receipt apply(
            KeyedStateStore.Key key,
            KeyedStateStore.Lease lease,
            KeyedStateStore.Transition transition,
            JdbcJournalWatermarks.Candidate watermark
        );
    }

    record FinalInput(RuleStartCheckpoint.JournalCut cut, String inputDigest, ScalarValue value) {}

    WindowPreview preview(long byteBudget);

    /** The proof of a window that was opened without one, or null while there is none. */
    UUID discoverProof();

    VclSourceCoverage coverage(UUID proof);

    FinalInput finalInput(VclSourceCoverage proof);

    void authorize();

    KeyedStateStore.Receipt commit(
        KeyedStateStore.Key key,
        KeyedStateStore.Lease lease,
        KeyedStateStore.Transition transition,
        JdbcJournalWatermarks.Candidate watermark
    );
}

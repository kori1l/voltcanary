package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.vcl.VclDocument;
import java.util.List;
import java.util.Map;

/** The reviewed rule of one deployment at its start cut, with its live owner checks. */
record ReviewedInput(
    VclDocument document,
    SourceBindingSnapshots.Target target,
    SourceCaptureSnapshot start,
    AutomationGrantSnapshot grant,
    EvidencePolicySnapshot policy,
    ReviewedRuleNodes nodes,
    boolean references
) {
    RuleCompilationSnapshot snapshot(SourceCaptureSnapshot journal) {
        return new RuleCompilationSnapshot(
            document,
            null,
            null,
            grant,
            policy,
            List.of(target),
            List.of(),
            Map.of(target, journal)
        );
    }
}

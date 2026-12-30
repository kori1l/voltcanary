package com.voltcanary.aiagent.domain.outcome;

import java.util.ArrayList;
import java.util.List;

/**
 * Deterministic postconditions of one prepared candidate. No provider, browser, repository or owning
 * service is called. One failed check rejects the whole compound candidate.
 */
public final class DashboardOutcomeVerifier {

    private DashboardOutcomeVerifier() {}

    public static VerificationReport verify(VerificationInput input) {
        var failures = new ArrayList<VerificationFailure>();
        var differences = new ArrayList<DashboardDifference>();
        var candidate = DefinitionView.read(input.candidate(), failures::add);
        var base = input.base() == null ? null : DefinitionView.read(input.base(), failures::add);
        // Later checks compare identities and placements, so an unreadable definition ends here.
        if (!failures.isEmpty()) return report(
            VerificationStatus.REJECTED,
            input,
            failures,
            differences
        );
        GoalChecks.verify(input, failures::add);
        OutcomeChecks.verify(input, base, candidate, failures::add);
        LayoutChecks.geometry(candidate.layouts(), failures::add);
        if (base != null) {
            PreservationChecks.verify(input, base, candidate, failures::add, differences::add);
            LayoutChecks.preservation(input.mask(), base, candidate, failures::add);
            LayoutChecks.differences(base.layouts(), candidate.layouts(), differences::add);
        }
        boolean unchanged = base != null && base.sameAs(candidate);
        boolean satisfied = failures.isEmpty() && !input.outcomes().isEmpty();
        if (unchanged && !satisfied) failures.add(
            VerificationFailure.of(VerificationCheck.EFFECT_PRESENT)
        );
        var status = !failures.isEmpty()
            ? VerificationStatus.REJECTED
            : unchanged
              ? VerificationStatus.ALREADY_SATISFIED
              : VerificationStatus.APPLIED;
        return report(status, input, failures, differences);
    }

    private static VerificationReport report(
        VerificationStatus status,
        VerificationInput input,
        List<VerificationFailure> failures,
        List<DashboardDifference> differences
    ) {
        return VerificationReport.of(status, input, failures, differences);
    }
}

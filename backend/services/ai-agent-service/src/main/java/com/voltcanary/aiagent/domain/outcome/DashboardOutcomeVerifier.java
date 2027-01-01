package com.voltcanary.aiagent.domain.outcome;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
        return verdict(input, base, candidate, failures, differences);
    }

    /**
     * Edit of root fields in a definition that the assistant did not compose. Its widgets and layouts
     * must stay equal to the base; their own quality is the owner's matter and blocks nothing.
     */
    public static VerificationReport verifyRootEdit(VerificationInput input) {
        var failures = new ArrayList<VerificationFailure>();
        var differences = new ArrayList<DashboardDifference>();
        var base = DefinitionView.read(input.base(), DashboardOutcomeVerifier::unjudged);
        var candidate = DefinitionView.read(input.candidate(), DashboardOutcomeVerifier::unjudged);
        GoalChecks.verify(input, failures::add);
        OutcomeChecks.facts(input, base, candidate, failures::add);
        PreservationChecks.verify(input, base, candidate, failures::add, differences::add);
        LayoutChecks.preservation(input.mask(), base, candidate, failures::add);
        return verdict(input, base, candidate, failures, differences);
    }

    private static VerificationReport verdict(
        VerificationInput input,
        DefinitionView base,
        DefinitionView candidate,
        List<VerificationFailure> failures,
        List<DashboardDifference> differences
    ) {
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

    /** Differences between two readable definitions, without a verdict on who asked for them. */
    public static List<DashboardDifference> differences(
        PreparedDefinition base,
        PreparedDefinition candidate
    ) {
        var input = new VerificationInput(
            base,
            candidate,
            new DashboardChangeMask(Set.of(), Map.of()),
            List.of(),
            List.of(),
            List.of(),
            Set.of()
        );
        var differences = new ArrayList<DashboardDifference>();
        var before = DefinitionView.read(base, DashboardOutcomeVerifier::unjudged);
        var after = DefinitionView.read(candidate, DashboardOutcomeVerifier::unjudged);
        PreservationChecks.verify(
            input,
            before,
            after,
            DashboardOutcomeVerifier::unjudged,
            differences::add
        );
        LayoutChecks.differences(before.layouts(), after.layouts(), differences::add);
        return differences.stream().limit(VerificationReport.MAX_LISTED_DIFFERENCES).toList();
    }

    private static void unjudged(VerificationFailure ignored) {}

    private static VerificationReport report(
        VerificationStatus status,
        VerificationInput input,
        List<VerificationFailure> failures,
        List<DashboardDifference> differences
    ) {
        return VerificationReport.of(status, input, failures, differences);
    }
}

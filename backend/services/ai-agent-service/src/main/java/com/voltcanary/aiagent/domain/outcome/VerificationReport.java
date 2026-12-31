package com.voltcanary.aiagent.domain.outcome;

import java.util.List;

/**
 * Verdict for exactly one candidate digest. Totals stay exact when the listed details are capped, and a
 * capped list never changes the status.
 */
public record VerificationReport(
    VerificationStatus status,
    String baseDigest,
    String candidateDigest,
    List<VerificationFailure> failures,
    int failureCount,
    List<DashboardDifference> differences,
    int differenceCount
) {
    public static final int MAX_LISTED_FAILURES = 32;
    /** Holds every placement change of a full dashboard and leaves room for field changes. */
    public static final int MAX_LISTED_DIFFERENCES = 512;

    static VerificationReport of(
        VerificationStatus status,
        VerificationInput input,
        List<VerificationFailure> failures,
        List<DashboardDifference> differences
    ) {
        return new VerificationReport(
            status,
            input.base() == null ? null : input.base().digest(),
            input.candidate().digest(),
            failures.stream().limit(MAX_LISTED_FAILURES).toList(),
            failures.size(),
            differences.stream().limit(MAX_LISTED_DIFFERENCES).toList(),
            differences.size()
        );
    }

    /** Only an applied change may become a new review; an already satisfied one keeps the base. */
    public boolean acceptsNewReview() {
        return status == VerificationStatus.APPLIED;
    }
}

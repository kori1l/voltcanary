package com.voltcanary.analytics.vcl;

import com.voltcanary.vcl.VclException;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** One immutable compiled bundle of a rule and the period in which it accepts work. */
public record RuleDeployment(
    UUID actor,
    UUID account,
    UUID rule,
    UUID epoch,
    UUID bundle,
    String bundleDigest,
    UUID grant,
    RuleDeploymentState state,
    long revision,
    Instant drainBefore,
    CutoverStart start,
    Instant resumeFrom
) {
    public RuleDeployment(
        UUID actor,
        UUID account,
        UUID rule,
        UUID epoch,
        UUID bundle,
        String bundleDigest,
        UUID grant,
        RuleDeploymentState state,
        long revision
    ) {
        this(
            actor,
            account,
            rule,
            epoch,
            bundle,
            bundleDigest,
            grant,
            state,
            revision,
            null,
            null,
            null
        );
    }

    /** Whether both were staged from the same request; the state is not part of it. */
    public boolean sameIdentity(RuleDeployment other) {
        return (
            actor.equals(other.actor) &&
            account.equals(other.account) &&
            rule.equals(other.rule) &&
            epoch.equals(other.epoch) &&
            bundle.equals(other.bundle) &&
            bundleDigest.equals(other.bundleDigest) &&
            grant.equals(other.grant)
        );
    }

    /** The next revision after a state change; a drain that was running has ended. */
    public RuleDeployment changedTo(RuleDeploymentState next) {
        return new RuleDeployment(
            actor,
            account,
            rule,
            epoch,
            bundle,
            bundleDigest,
            grant,
            next,
            revision + 1,
            null,
            start,
            resumeFrom
        );
    }

    public boolean acceptsExistingWork() {
        return state == RuleDeploymentState.ACTIVE || state == RuleDeploymentState.DRAINING;
    }

    public boolean permitsOwnerInspection() {
        return acceptsExistingWork() || state == RuleDeploymentState.ACTIVATING;
    }

    public boolean includesWindow(Instant openedAt) {
        return (
            includesSessionObservation(openedAt) &&
            (drainBefore == null || openedAt.isBefore(drainBefore))
        );
    }

    public boolean includesSessionObservation(Instant at) {
        return (
            acceptsExistingWork() &&
            (start == null || !at.isBefore(start.boundary())) &&
            (resumeFrom == null || !at.isBefore(resumeFrom))
        );
    }

    public record CutoverStart(UUID predecessor, Instant boundary, String checkpointDigest) {
        public CutoverStart {
            Objects.requireNonNull(boundary);
            require(boundary.getNano() % 1000 == 0, "DEPLOYMENT_BOUNDARY_INVALID");
            require(
                checkpointDigest != null && checkpointDigest.matches("[0-9a-f]{64}"),
                "DEPLOYMENT_CHECKPOINT_INVALID"
            );
        }
    }

    private static void require(boolean valid, String code) {
        if (!valid) {
            throw new VclException(code, "");
        }
    }
}

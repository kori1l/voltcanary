package com.voltcanary.analytics.vcl;

import com.voltcanary.vcl.VclException;
import java.time.Instant;
import java.util.UUID;

/** Lifecycle admission evaluated against the deployment locked by the owner transaction. */
public final class RuleDeploymentPolicy {

    private RuleDeploymentPolicy() {}

    public static void requireActivation(RuleDeploymentState state) {
        switch (state) {
            case STAGED, ACTIVE -> {
            }
            case REVOKED, PAUSED, DRAINING, ACTIVATING -> throw new VclException(
                "DEPLOYMENT_" + state,
                ""
            );
        }
    }

    public enum CutoverMode {
        REPLAY,
        PREPARE,
        ACTIVATE,
    }

    public static CutoverMode cutover(
        UUID previousRule,
        RuleDeployment next,
        RuleDeployment.CutoverStart requested,
        String requestedDocument,
        String compiledDocument,
        boolean recipeMatches,
        boolean finish
    ) {
        require(
            previousRule == null || previousRule.equals(next.rule()),
            "DEPLOYMENT_CUTOVER_SCOPE_CHANGED"
        );
        require(requestedDocument.equals(compiledDocument), "DEPLOYMENT_BUNDLE_CHANGED");
        if (
            next.state() == RuleDeploymentState.ACTIVATING ||
            next.state() == RuleDeploymentState.ACTIVE
        ) {
            require(requested.equals(next.start()), "START_CHECKPOINT_CHANGED");
            require(recipeMatches, "START_CHECKPOINT_CHANGED");
        }
        if (next.state() == RuleDeploymentState.ACTIVE) {
            return CutoverMode.REPLAY;
        }
        require(
            next.state() == RuleDeploymentState.ACTIVATING ||
                (!finish && next.state() == RuleDeploymentState.STAGED),
            "DEPLOYMENT_CHANGED"
        );
        return finish ? CutoverMode.ACTIVATE : CutoverMode.PREPARE;
    }

    public static void requireReadiness(
        String expectedBundle,
        String expectedCheckpoint,
        String readyBundle,
        String readyCheckpoint
    ) {
        require(
            readyBundle.equals(expectedBundle) && readyCheckpoint.equals(expectedCheckpoint),
            "EVALUATOR_READINESS_CHANGED"
        );
    }

    public static void requirePredecessor(RuleDeployment previous, Instant boundary) {
        require(previous.state() == RuleDeploymentState.ACTIVE, "DEPLOYMENT_CHANGED");
        require(
            previous.start() == null || boundary.isAfter(previous.start().boundary()),
            "DEPLOYMENT_BOUNDARY_INVALID"
        );
    }

    public static void requireResumeBoundary(Instant pausedAt, Instant boundary) {
        require(
            pausedAt == null || !boundary.isBefore(pausedAt),
            "DEPLOYMENT_RESUME_BOUNDARY_INVALID"
        );
    }

    private static void require(boolean valid, String code) {
        if (!valid) {
            throw new VclException(code, "");
        }
    }
}

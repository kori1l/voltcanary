package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.orchestration.contract.FocusOrigin;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.service.ExplicitDashboardLookup;
import java.util.Optional;
import java.util.UUID;

/**
 * The reviewed work that a request refers to. A recent result offers context for a later edit; it is
 * never treated as an explicit selection and never reaches unrelated workflows.
 */
public record ReviewSubject(UUID reviewId, FocusOrigin origin) {
    /** The dashboard offered to the planner: selected, focused, or produced by the latest receipt. */
    static Optional<ReviewSubject> forPlanner(String selectedReviewId, IntentPlans.State state) {
        if (selectedReviewId != null) {
            return selected(selectedReviewId);
        }
        if (focusedOnOtherWork(state)) {
            return recentDashboard(state).or(() -> focused(state));
        }
        return focused(state).or(() -> recentDashboard(state));
    }

    /** The dashboard that the user named by ID; the step then has no review of ours as its base. */
    public static Optional<String> requestedDashboard(IntentPlans.ModelInput input) {
        return Optional.ofNullable(
            input.resolvedInputs().get(ExplicitDashboardLookup.TARGET_FIELD)
        ).map(id -> UUID.fromString(id.asText()).toString());
    }

    /** The base of the step being prepared. Only a draft edit may continue from a recent result. */
    public static Optional<ReviewSubject> forStep(
        String selectedReviewId,
        IntentPlans.State state
    ) {
        boolean editsDraft = state
            .steps()
            .stream()
            .filter(step -> step.status() == StepStatus.PREPARING)
            .anyMatch(step -> DashboardSkillContract.UPDATE.equals(step.intentId()));
        if (editsDraft) {
            return forPlanner(selectedReviewId, state);
        }
        return selectedReviewId == null ? focused(state) : selected(selectedReviewId);
    }

    private static Optional<ReviewSubject> selected(String reviewId) {
        return Optional.of(
            new ReviewSubject(UUID.fromString(reviewId), FocusOrigin.USER_SELECTION)
        );
    }

    private static Optional<ReviewSubject> focused(IntentPlans.State state) {
        return Optional.ofNullable(state.focus().reviewId()).map(id ->
            new ReviewSubject(UUID.fromString(id), FocusOrigin.ACTIVE_PLAN)
        );
    }

    private static Optional<ReviewSubject> recentDashboard(IntentPlans.State state) {
        String factId = state.focus().dashboardRef();
        return state
            .facts()
            .stream()
            .filter(fact -> fact.fact().factId().equals(factId))
            .findFirst()
            .map(fact -> new ReviewSubject(fact.output().reviewId(), FocusOrigin.RECENT_RESULT));
    }

    private static boolean focusedOnOtherWork(IntentPlans.State state) {
        return state
            .steps()
            .stream()
            .filter(step -> step.stepId().equals(state.focus().stepId()))
            .anyMatch(step -> !DashboardSkillContract.supports(step.intentId()));
    }
}

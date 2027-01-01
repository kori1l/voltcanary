package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import java.util.List;
import java.util.Optional;

/** The one edit that a dashboard review allows, shared by planner choices and the preparation fence. */
enum DashboardEditAvailability {
    PREVIEW_REFINEMENT(DashboardSkillContract.REFINE),
    DRAFT_UPDATE(DashboardSkillContract.UPDATE),
    UNAVAILABLE(null);

    private static final List<String> EDIT_INTENTS = List.of(
        DashboardSkillContract.REFINE,
        DashboardSkillContract.UPDATE
    );

    private final String intent;

    DashboardEditAvailability(String intent) {
        this.intent = intent;
    }

    /**
     * An existing draft is guarded by its owner's version, so an update review stays editable. A
     * creation review is editable before execution, or through the draft that its execution saved.
     */
    static DashboardEditAvailability of(AgentTool tool, ReviewedPlanStatus status) {
        if (tool == AgentTool.UPDATE_DASHBOARD_DRAFT) {
            return DRAFT_UPDATE;
        }
        if (tool != AgentTool.CREATE_DASHBOARD) {
            return UNAVAILABLE;
        }
        return switch (status) {
            case SUCCESS -> DRAFT_UPDATE;
            case READY, SUPERSEDED -> PREVIEW_REFINEMENT;
            case NEEDS_INPUT, RUNNING, UNKNOWN, EXPIRED, PARTIAL_SUCCESS, FAILED -> UNAVAILABLE;
        };
    }

    Optional<String> requiredIntent() {
        return Optional.ofNullable(intent);
    }

    List<String> unavailableIntents() {
        return EDIT_INTENTS.stream()
            .filter(candidate -> !candidate.equals(intent))
            .toList();
    }
}

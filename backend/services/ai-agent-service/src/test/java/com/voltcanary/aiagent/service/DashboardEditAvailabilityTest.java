package com.voltcanary.aiagent.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class DashboardEditAvailabilityTest {

    @ParameterizedTest
    @EnumSource(ReviewedPlanStatus.class)
    void creationOffersOneEditOnlyBeforeExecutionOrAfterSuccess(ReviewedPlanStatus status) {
        var expected = switch (status) {
            case READY, SUPERSEDED -> DashboardEditAvailability.PREVIEW_REFINEMENT;
            case SUCCESS -> DashboardEditAvailability.DRAFT_UPDATE;
            default -> DashboardEditAvailability.UNAVAILABLE;
        };
        assertEquals(expected, DashboardEditAvailability.of(AgentTool.CREATE_DASHBOARD, status));
    }

    @Test
    void theRequiredIntentIsNeverListedAsUnavailable() {
        for (var availability : DashboardEditAvailability.values()) {
            availability
                .requiredIntent()
                .ifPresent(intent ->
                    assertFalse(availability.unavailableIntents().contains(intent))
                );
        }
        assertEquals(Optional.empty(), DashboardEditAvailability.UNAVAILABLE.requiredIntent());
        assertEquals(
            List.of(DashboardSkillContract.REFINE, DashboardSkillContract.UPDATE),
            DashboardEditAvailability.UNAVAILABLE.unavailableIntents()
        );
    }

    @Test
    void otherActionsAreNotEditableDashboards() {
        assertEquals(
            DashboardEditAvailability.UNAVAILABLE,
            DashboardEditAvailability.of(AgentTool.CREATE_DEVICE, ReviewedPlanStatus.SUCCESS)
        );
    }
}

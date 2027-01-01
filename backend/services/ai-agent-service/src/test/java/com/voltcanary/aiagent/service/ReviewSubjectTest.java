package com.voltcanary.aiagent.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.FactConfirmation;
import com.voltcanary.aiagent.orchestration.contract.FocusOrigin;
import com.voltcanary.aiagent.orchestration.contract.ParameterOrigin;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReviewSubjectTest {

    private static final String DASHBOARD_FACT = "created-dashboard";
    private static final UUID SAVED = UUID.randomUUID();
    private static final UUID FOCUSED = UUID.randomUUID();
    private static final UUID SELECTED = UUID.randomUUID();

    @Test
    void aSelectionWinsOverFocusAndRecentResult() {
        assertEquals(
            Optional.of(new ReviewSubject(SELECTED, FocusOrigin.USER_SELECTION)),
            ReviewSubject.forPlanner(
                SELECTED.toString(),
                state(DashboardSkillContract.CREATE, FOCUSED)
            )
        );
    }

    @Test
    void dashboardReviewInFocusWinsOverAnEarlierSavedDashboard() {
        assertEquals(
            Optional.of(new ReviewSubject(FOCUSED, FocusOrigin.ACTIVE_PLAN)),
            ReviewSubject.forPlanner(null, state(DashboardSkillContract.UPDATE, FOCUSED))
        );
    }

    @Test
    void reviewOfOtherWorkDoesNotHideTheSavedDashboardFromThePlanner() {
        assertEquals(
            Optional.of(new ReviewSubject(SAVED, FocusOrigin.RECENT_RESULT)),
            ReviewSubject.forPlanner(null, state(AgentTool.CREATE_ALERT_RULE.name(), FOCUSED))
        );
    }

    @Test
    void onlyADraftEditStepInheritsARecentResult() {
        assertEquals(
            Optional.of(new ReviewSubject(SAVED, FocusOrigin.RECENT_RESULT)),
            ReviewSubject.forStep(null, state(DashboardSkillContract.UPDATE, null))
        );
        assertEquals(
            Optional.empty(),
            ReviewSubject.forStep(null, state(AgentTool.CREATE_ALERT_RULE.name(), null))
        );
    }

    private IntentPlans.State state(String intent, UUID focusedReview) {
        var step = new AssistantProtocol.StepState(
            "step",
            intent,
            "1",
            AssistantProtocol.VERSION,
            1L,
            List.of(),
            List.of(),
            List.of("goal"),
            StepStatus.PREPARING,
            null,
            null,
            null
        );
        var saved = new IntentPlans.Confirmed(
            new AssistantProtocol.Fact(
                DASHBOARD_FACT,
                "dashboardId",
                null,
                ParameterOrigin.DOMAIN_RECEIPT,
                null,
                SAVED.toString(),
                FactConfirmation.CONFIRMED
            ),
            "dashboard-id",
            new IntentPlans.Output(
                "dashboardId",
                "dashboard-id",
                SAVED,
                UUID.randomUUID(),
                "/dashboardId",
                PlanningResourceKind.DASHBOARD
            )
        );
        return new IntentPlans.State(
            UUID.randomUUID(),
            UUID.randomUUID(),
            1L,
            PlanStatus.ACTIVE,
            List.of(step),
            List.of(),
            List.of(saved),
            null,
            new AssistantProtocol.Focus(
                null,
                DASHBOARD_FACT,
                focusedReview == null ? null : focusedReview.toString(),
                focusedReview == null ? null : "step",
                FocusOrigin.ACTIVE_PLAN
            ),
            Map.of(),
            Map.of(),
            Map.of(),
            "policy",
            "1",
            Instant.EPOCH,
            List.of()
        );
    }
}

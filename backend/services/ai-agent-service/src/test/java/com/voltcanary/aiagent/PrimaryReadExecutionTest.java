package com.voltcanary.aiagent;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.adapter.PrimaryOrchestrationJournal;
import com.voltcanary.aiagent.dto.ExecutePlanResponse;
import com.voltcanary.aiagent.dto.PlanResponse;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanActions;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.service.AiAgentOrchestrator;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.service.PrimaryAssistant;
import com.voltcanary.aiagent.service.PrimaryRuntime;
import com.voltcanary.common.security.UserRole;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class PrimaryReadExecutionTest {

    private final PrimaryRuntime runtime = mock(PrimaryRuntime.class);
    private final IntentPlanActions actions = mock(IntentPlanActions.class);
    private final PrimaryOrchestrationJournal journal = mock(PrimaryOrchestrationJournal.class);
    private final IntentPlanStore plans = mock(IntentPlanStore.class);
    private final AiAgentOrchestrator reviews = mock(AiAgentOrchestrator.class);
    private final AuthorizedPlanningContext authority = mock(AuthorizedPlanningContext.class);
    private final PrimaryAssistant bridge = new PrimaryAssistant(
        runtime,
        journal,
        plans,
        null,
        reviews,
        null,
        null,
        authority,
        new ObjectMapper(),
        null,
        null,
        null
    );
    private final AuthenticatedUser user = new AuthenticatedUser(
        UUID.randomUUID(),
        "fixture@example.invalid",
        UserRole.USER
    );
    private final UUID review = UUID.randomUUID();
    private final UUID plan = UUID.randomUUID();
    private final AuthorizedPlanningContext.Scope scope = new AuthorizedPlanningContext.Scope(
        user.userId(),
        UUID.randomUUID()
    );

    private PlanResponse reviewed(boolean requiresConfirmation) {
        when(authority.scope(user, "Bearer fixture")).thenReturn(scope);
        when(journal.review(scope, review)).thenReturn(
            Optional.of(new PrimaryOrchestrationJournal.Binding(plan, "read"))
        );
        var response = mock(PlanResponse.class);
        when(response.confirmationRequired()).thenReturn(requiresConfirmation);
        when(reviews.getPlan(user, review, "Bearer fixture")).thenReturn(response);
        return response;
    }

    @Test
    void readButtonWithFalseConfirmationStillUsesTheExactVersionedGraphExecution() {
        var response = reviewed(false);
        var state = mock(IntentPlans.State.class);
        when(state.planId()).thenReturn(plan);
        when(state.revision()).thenReturn(7L);
        when(plans.read(scope, plan)).thenReturn(state);
        when(plans.request(eq(scope), eq(plan), any())).thenReturn("{\"expectedRevision\":7}");
        when(runtime.actions()).thenReturn(actions);
        var result = new ExecutePlanResponse(review, ReviewedPlanStatus.SUCCESS, List.of());
        when(response.execution()).thenReturn(result);
        assertEquals(
            result,
            bridge.execute(user, review, false, 3, "exact-digest", "Bearer fixture")
        );
        var request = ArgumentCaptor.forClass(AssistantProtocol.ConfirmationRequest.class);
        verify(actions).confirm(any(), eq(plan), request.capture());
        assertEquals(review.toString(), request.getValue().reviewId());
        assertEquals(3L, request.getValue().expectedVersion());
        assertEquals("exact-digest", request.getValue().payloadDigest());
        assertEquals(7L, request.getValue().expectedRevision());
    }

    @Test
    void mutationStillRequiresExplicitConfirmationBeforeAnyDispatch() {
        reviewed(true);
        var failure = assertThrows(IntentPlans.Rejected.class, () ->
            bridge.execute(user, review, false, 3, "exact-digest", "Bearer fixture")
        );
        assertEquals("CONFIRMATION_REQUIRED", failure.getMessage());
        verifyNoInteractions(runtime);
        verify(plans, never()).read(any(), any());
    }
}

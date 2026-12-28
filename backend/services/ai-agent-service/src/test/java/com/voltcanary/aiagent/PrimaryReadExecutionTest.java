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
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.service.PrimaryAssistant;
import com.voltcanary.common.security.UserRole;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class PrimaryReadExecutionTest {

    private final PrimaryAssistant.Ports ports = mock(
        PrimaryAssistant.Ports.class,
        RETURNS_DEEP_STUBS
    );
    private final PrimaryAssistant bridge = new PrimaryAssistant(ports);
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
        when(ports.authority().scope(user, "Bearer fixture")).thenReturn(scope);
        when(ports.journal().review(scope, review)).thenReturn(
            Optional.of(new PrimaryOrchestrationJournal.Binding(plan, "read"))
        );
        var response = mock(PlanResponse.class);
        when(response.confirmationRequired()).thenReturn(requiresConfirmation);
        when(ports.reviews().getPlan(user, review, "Bearer fixture")).thenReturn(response);
        return response;
    }

    @Test
    void readButtonWithFalseConfirmationStillUsesTheExactVersionedGraphExecution() {
        var response = reviewed(false);
        var state = mock(IntentPlans.State.class);
        when(state.planId()).thenReturn(plan);
        when(state.revision()).thenReturn(7L);
        when(ports.plans().read(scope, plan)).thenReturn(state);
        when(ports.plans().request(eq(scope), eq(plan), any())).thenReturn(
            "{\"expectedRevision\":7}"
        );
        when(ports.mapper()).thenReturn(new ObjectMapper());
        var result = new ExecutePlanResponse(review, ReviewedPlanStatus.SUCCESS, List.of());
        when(response.execution()).thenReturn(result);
        assertEquals(
            result,
            bridge.execute(user, review, false, 3, "exact-digest", "Bearer fixture")
        );
        var request = ArgumentCaptor.forClass(AssistantProtocol.ConfirmationRequest.class);
        verify(ports.runtime().actions()).confirm(any(), eq(plan), request.capture());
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
        verifyNoInteractions(ports.runtime());
        verify(ports.plans(), never()).read(any(), any());
    }
}

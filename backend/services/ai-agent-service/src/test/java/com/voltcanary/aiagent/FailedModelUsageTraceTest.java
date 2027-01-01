package com.voltcanary.aiagent;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.adapter.CommercialAttempts;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.ModelAttemptPhase;
import com.voltcanary.aiagent.orchestration.contract.ModelAttemptStatus;
import com.voltcanary.aiagent.orchestration.contract.ModelOutputMode;
import com.voltcanary.aiagent.orchestration.contract.ModelRouteReason;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import com.voltcanary.aiagent.orchestration.routing.BudgetedModelCalls;
import com.voltcanary.aiagent.orchestration.routing.ModelAttemptOutcome;
import com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected;
import com.voltcanary.aiagent.orchestration.routing.ModelRouting;
import com.voltcanary.aiagent.port.AssistantTraceRecorder;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.common.web.Commercial.Decision;
import com.voltcanary.common.web.Commercial.Meter;
import com.voltcanary.common.web.Commercial.Outcome;
import com.voltcanary.common.web.Commercial.Permit;
import com.voltcanary.common.web.Commercial.Phase;
import com.voltcanary.common.web.Commercial.Reason;
import com.voltcanary.common.web.Commercial.Recovery;
import com.voltcanary.common.web.Commercial.Settlement;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.common.web.UsageDenied;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FailedModelUsageTraceTest {

    @Test
    void malformedFunctionalResponseRetainsUsageInLedgerAndFailedTraceWithoutRepeatingExchange() {
        var mapper = new ObjectMapper();
        var ledger = mock(AttemptLedger.class);
        var turn = new AttemptLedger.Turn(
            new AuthorizedPlanningContext.Scope(UUID.randomUUID(), UUID.randomUUID()),
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID()
        );
        String body = "{}";
        var route = new ModelRouting.Route(
            new AssistantProtocol.Candidate(
                "provider",
                "model",
                null,
                128000L,
                112000L,
                12000L,
                ModelOutputMode.JSON_TEXT,
                null
            ),
            ModelRouting.estimate(body, 12000, 4096),
            100000,
            null,
            ModelRouteReason.PINNED_EXPLICIT
        );
        var attempt = new AttemptLedger.Attempt(
            UUID.randomUUID(),
            ModelAttemptPhase.PLANNER,
            null,
            SkillRegistry.digest(body),
            "policy",
            "1",
            "1",
            "1",
            "1",
            route
        );
        when(ledger.reserve(turn, attempt)).thenReturn(
            new AttemptLedger.Receipt(true, ModelAttemptStatus.STARTED, null)
        );
        when(ledger.remainingTimeMillis(turn)).thenReturn(1000L);
        var outcomes = new ArrayList<Map<String, Object>>();
        AssistantTraceRecorder traces = (
            correlation,
            call,
            stage,
            status,
            code,
            duration,
            details
        ) -> {
            if (stage.equals("MODEL_CALL") && status == TraceStatus.FAILED) {
                outcomes.add(details);
            }
        };
        var usage = new AssistantProtocol.Usage(123L, 12L, 45L, 20L, null);
        var exchange = mock(BudgetedModelCalls.SingleExchange.class, CALLS_REAL_METHODS);
        try {
            when(
                exchange.send(
                    eq(body),
                    eq(route),
                    longThat(timeout -> timeout > 0 && timeout <= 1000)
                )
            ).thenReturn(new BudgetedModelCalls.Reply(ModelOutputMode.JSON_TEXT, "{}", usage));
        } catch (Exception impossible) {
            throw new AssertionError(impossible);
        }
        when(exchange.normalize(any(), eq(body))).thenAnswer(invocation ->
            invocation.getArgument(0)
        );
        var correlation = new AssistantTraceRecorder.Correlation(
            turn.owner(),
            turn.conversationId(),
            UUID.randomUUID(),
            turn.turnId(),
            UUID.randomUUID()
        );
        var authority = mock(CommercialClient.class);
        var paid = new CommercialAttempts(ledger, authority);
        var denied = new UsageDenied(
            new Decision(Reason.UNAVAILABLE, Recovery.RETRY_LATER, Meter.PROVIDER, 0, null)
        );
        when(authority.require(any())).thenThrow(denied);
        assertThrows(UsageDenied.class, () ->
            new BudgetedModelCalls(paid, new ProtocolValidator(mapper), traces).call(
                turn,
                attempt,
                body,
                "plannerResponse",
                correlation,
                exchange,
                ignored -> {}
            )
        );
        verifyNoInteractions(exchange);
        doReturn(
            new Permit(
                new Decision(Reason.AVAILABLE, Recovery.CONTINUE, Meter.PROVIDER, 0, null),
                Phase.RESERVED,
                Instant.MAX,
                false
            )
        )
            .when(authority)
            .require(any());
        assertThrows(ModelProposalRejected.class, () ->
            new BudgetedModelCalls(paid, new ProtocolValidator(mapper), traces).call(
                turn,
                attempt,
                body,
                "plannerResponse",
                correlation,
                exchange,
                ignored -> {}
            )
        );
        assertEquals(1, outcomes.size());
        assertEquals(usage, outcomes.getFirst().get("usage"));
        assertEquals(
            Map.of(
                "jsonObject",
                true,
                "hasQuestion",
                false,
                "hasCommand",
                false,
                "stepCount",
                0,
                "operationCount",
                0
            ),
            outcomes.getFirst().get("proposalShape")
        );
        verify(authority).settle(
            new Settlement(
                turn.owner().accountId(),
                attempt.callId(),
                Outcome.FAILED,
                usage.inputTokens(),
                usage.outputTokens(),
                usage.costMicros()
            )
        );
        verify(ledger).finish(turn, attempt.callId(), ModelAttemptOutcome.FAILED, usage, null);
        try {
            verify(exchange, times(1)).send(
                eq(body),
                eq(route),
                longThat(timeout -> timeout > 0 && timeout <= 1000)
            );
        } catch (Exception impossible) {
            throw new AssertionError(impossible);
        }
    }
}

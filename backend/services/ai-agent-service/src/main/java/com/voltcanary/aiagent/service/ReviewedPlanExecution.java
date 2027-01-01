package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.conversation.AssistantTraces;
import com.voltcanary.aiagent.dto.ExecutePlanRequest;
import com.voltcanary.aiagent.dto.ExecutePlanResponse;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.trace.AssistantTrace;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Runs a confirmed review through the engine that prepared it and traces the outcome. */
@Service
@RequiredArgsConstructor
public class ReviewedPlanExecution {

    private final PrimaryAssistant primary;
    private final AuthorizedPlanningContext contexts;
    private final AssistantTraces traces;
    private final AiAgentOrchestrator orchestrator;

    public ExecutePlanResponse execute(
        AuthenticatedUser user,
        UUID planId,
        ExecutePlanRequest request,
        String authorization
    ) {
        if (primary.mapped(user, planId, authorization)) {
            return primary.execute(
                user,
                planId,
                request.confirmed(),
                request.expectedVersion(),
                request.payloadDigest(),
                authorization
            );
        }
        var correlation = traces.plan(contexts.scope(user, authorization), planId);
        try (
            var session = correlation.map(value -> AssistantTrace.open(traces, value)).orElse(null);
            var execution = AssistantTrace.start("EXECUTION", Map.of("reviewId", planId))
        ) {
            var result = orchestrator.execute(
                user,
                planId,
                request.confirmed(),
                authorization,
                request.expectedVersion(),
                request.payloadDigest()
            );
            var details = Map.<String, Object>of("executionStatus", result.status());
            if (result.status() == ReviewedPlanStatus.SUCCESS) {
                execution.success(details);
            } else {
                execution.failure("EXECUTION_" + result.status(), details);
            }
            return result;
        }
    }
}

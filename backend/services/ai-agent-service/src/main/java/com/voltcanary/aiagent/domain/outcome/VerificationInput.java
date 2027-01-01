package com.voltcanary.aiagent.domain.outcome;

import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Everything the verifier may rely on. The base is null only for an initial creation. Goals, deferrals
 * and user message IDs come from durable server state, never from the operation writer.
 */
public record VerificationInput(
    PreparedDefinition base,
    PreparedDefinition candidate,
    DashboardChangeMask mask,
    List<AssistantProtocol.Goal> goals,
    List<GoalOutcome> outcomes,
    List<GoalDeferral> deferrals,
    Set<String> userMessageIds
) {
    public VerificationInput {
        Objects.requireNonNull(candidate, "Candidate definition is required");
        Objects.requireNonNull(mask, "Compiler mask is required");
        goals = List.copyOf(goals);
        outcomes = List.copyOf(outcomes);
        deferrals = List.copyOf(deferrals);
        userMessageIds = Set.copyOf(userMessageIds);
    }
}

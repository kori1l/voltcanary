package com.voltcanary.aiagent.orchestration.plan;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.orchestration.collaboration.RequirementAnswers;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Scope;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface IntentPlanStore {
    /** Rejection of a commit that was prepared from an older plan revision. */
    String STALE_REVISION = "LATE_OR_STALE_RESULT";
    /** Rejection of a request that was addressed to an older plan revision. */
    String REVISION_CHANGED = "REVISION_CHANGED";

    IntentPlans.Claim begin(
        Scope owner,
        IntentPlans.State seed,
        UUID requestId,
        long expectedRevision,
        OrchestrationRequestKind requestKind,
        String requestJson,
        String rawMessage,
        boolean interrupt
    );
    IntentPlans.State read(Scope owner, UUID planId);
    IntentPlans.State commit(
        IntentPlans.Token token,
        IntentPlans.State state,
        String reply,
        boolean terminal
    );
    Set<String> sourceMessages(Scope owner, UUID conversationId);
    List<IntentPlans.ResourceEvent> resources(
        Scope owner,
        UUID conversationId,
        long after,
        int limit
    );
    UUID conversation(Scope owner, UUID planId);
    IntentPlans.SourceMessage latestInput(Scope owner, UUID planId);
    String request(Scope owner, UUID planId, UUID requestId);
    IntentPlans.State submitRequirementAnswer(
        RequirementAnswers answers,
        Scope owner,
        UUID planId,
        JsonNode body
    );

    default IntentPlans.Claim begin(
        Scope owner,
        IntentPlans.State seed,
        UUID requestId,
        long expectedRevision,
        OrchestrationRequestKind requestKind,
        String requestJson,
        String rawMessage,
        boolean interrupt,
        Long conversationRevision
    ) {
        return begin(
            owner,
            seed,
            requestId,
            expectedRevision,
            requestKind,
            requestJson,
            rawMessage,
            interrupt
        );
    }
}

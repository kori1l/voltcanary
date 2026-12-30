package com.voltcanary.aiagent.orchestration.routing;

import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.RoutingPolicy;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Usage;
import com.voltcanary.aiagent.orchestration.contract.ModelAttemptPhase;
import com.voltcanary.aiagent.orchestration.contract.ModelAttemptPurpose;
import com.voltcanary.aiagent.orchestration.contract.ModelAttemptStatus;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Scope;
import java.util.UUID;

/** One durable owner of every planner, step, continuation, repair and format-correction call. */
public interface AttemptLedger {
    record Turn(Scope owner, UUID conversationId, UUID planId, UUID turnId) {}

    record Attempt(
        UUID callId,
        ModelAttemptPhase phase,
        String stepId,
        String requestDigest,
        String policyId,
        String policyVersion,
        String skillVersion,
        String schemaVersion,
        String contextVersion,
        ModelRouting.Route route,
        ModelAttemptPurpose purpose
    ) {
        public Attempt(
            UUID callId,
            ModelAttemptPhase phase,
            String stepId,
            String requestDigest,
            String policyId,
            String policyVersion,
            String skillVersion,
            String schemaVersion,
            String contextVersion,
            ModelRouting.Route route
        ) {
            this(
                callId,
                phase,
                stepId,
                requestDigest,
                policyId,
                policyVersion,
                skillVersion,
                schemaVersion,
                contextVersion,
                route,
                phase == ModelAttemptPhase.REPAIR
                    ? ModelAttemptPurpose.DOMAIN_RECOVERY
                    : ModelAttemptPurpose.PRIMARY
            );
        }
    }

    record Receipt(boolean newlyReserved, ModelAttemptStatus status, String responseJson) {}

    default void accepted(Turn turn, String digest) {}

    void open(Turn turn, RoutingPolicy policy);
    long remainingCost(Turn turn);
    long remainingTimeMillis(Turn turn);
    Receipt reserve(Turn turn, Attempt attempt);
    void finish(
        Turn turn,
        UUID callId,
        ModelAttemptOutcome outcome,
        Usage usage,
        String validatedResponseJson
    );

    default void abandon(Turn turn, UUID callId) {
        finish(turn, callId, ModelAttemptOutcome.FAILED, null, null);
    }

    void cancel(Turn turn);
}

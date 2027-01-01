package com.voltcanary.aiagent.orchestration.plan;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.conflict;
import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.reject;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Focus;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.TurnSubmit;
import com.voltcanary.aiagent.orchestration.contract.FocusOrigin;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import com.voltcanary.aiagent.service.PlanningInputGuard;
import com.voltcanary.common.business.failure.FailureKind;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Checks a submitted turn, opens or reads its plan and claims the plan for the turn. */
@RequiredArgsConstructor
public final class IntentTurnIntake {

    private final IntentPlanStore store;
    private final AgentGraphRunner runner;
    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final Clock clock;
    private final Duration planLifetime;
    private final OrchestrationPorts.Admissions admissions;

    IntentPlans.Claim claim(
        OrchestrationPorts.Session session,
        UUID conversation,
        UUID planId,
        TurnSubmit request,
        String policyId,
        String policyVersion,
        Long conversationRevision
    ) {
        validator.validate("turnSubmit", mapper.valueToTree(request));
        new PlanningInputGuard().validate(request.message(), Map.of());
        if (!request.routing().policyId().equals(policyId)) {
            throw conflict("ROUTING_POLICY_CHANGED");
        }
        var seed =
            planId == null
                ? seed(
                      conversation,
                      UUID.nameUUIDFromBytes(
                          (conversation + ":" + request.requestId()).getBytes(
                              StandardCharsets.UTF_8
                          )
                      ),
                      policyId,
                      policyVersion
                  )
                : store.read(session.owner(), planId);
        if (
            !seed.conversationId().equals(conversation) ||
            !seed.policyId().equals(policyId) ||
            !seed.policyVersion().equals(policyVersion)
        ) {
            throw conflict("PLAN_POLICY_OR_CONVERSATION_CHANGED");
        }
        requireEngineOrStoredReplay(seed, session, UUID.fromString(request.requestId()));
        return store.begin(
            session.owner(),
            seed,
            UUID.fromString(request.requestId()),
            request.expectedRevision(),
            OrchestrationRequestKind.TURN,
            json(request),
            request.message(),
            false,
            conversationRevision
        );
    }

    /** Accepts the claimed turn; a failure here ends the turn like a failure of any later step. */
    void admit(IntentTurn turn, TurnSubmit request) {
        if (
            request.replyToQuestionId() != null &&
            (turn.token.answeredQuestion() == null ||
                !turn.token.answeredQuestion().questionId().equals(request.replyToQuestionId()))
        ) {
            throw conflict("QUESTION_CHANGED");
        }
        if (
            Set.of(PlanStatus.CANCELLED, PlanStatus.EXPIRED, PlanStatus.SUCCEEDED).contains(
                turn.state.status()
            ) &&
            !turn.state.steps().isEmpty()
        ) {
            throw conflict("TERMINAL_PLAN_REQUIRES_NEW_PLAN");
        }
        admissions.accepted(
            new AttemptLedger.Turn(
                turn.session.owner(),
                turn.state.conversationId(),
                turn.state.planId(),
                UUID.fromString(request.requestId())
            ),
            SkillRegistry.digest(json(request))
        );
    }

    private void requireEngine(IntentPlans.State state) {
        var execution = state.execution();
        if (execution == null) {
            throw conflict("GRAPH_ENGINE_MIGRATION_REQUIRED");
        }
        if (
            !runner.engine().equals(execution.engine()) ||
            !runner.version().equals(execution.definition())
        ) {
            throw conflict("GRAPH_ENGINE_VERSION_CHANGED");
        }
    }

    private void requireEngineOrStoredReplay(
        IntentPlans.State state,
        OrchestrationPorts.Session session,
        UUID requestId
    ) {
        try {
            requireEngine(state);
        } catch (IntentPlans.Rejected incompatible) {
            // begin still checks the exact stored request digest and can only replay it.
            // A different engine must not block model-free reads of an existing request.
            try {
                store.request(session.owner(), state.planId(), requestId);
            } catch (IntentPlans.Rejected missing) {
                if (missing.kind() == FailureKind.NOT_FOUND) {
                    throw incompatible;
                }
                throw missing;
            }
        }
    }

    private IntentPlans.State seed(
        UUID conversation,
        UUID id,
        String policy,
        String policyVersion
    ) {
        return new IntentPlans.State(
            id,
            conversation,
            IntentPlans.INITIAL_REVISION,
            PlanStatus.ACTIVE,
            List.of(),
            List.of(),
            List.of(),
            null,
            new Focus(null, null, null, null, FocusOrigin.NONE),
            Map.of(),
            Map.of(),
            Map.of(),
            policy,
            policyVersion,
            clock.instant().plus(planLifetime),
            List.of(),
            new IntentPlans.GraphExecution(
                runner.engine(),
                runner.version(),
                null,
                null,
                "idle",
                IntentTurnNode.AUTHORIZE.id(),
                Map.of()
            )
        );
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException invalid) {
            throw reject("REQUEST_ENCODING");
        }
    }
}

package com.voltcanary.aiagent.orchestration.plan;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.reject;

import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.TurnSubmit;
import com.voltcanary.aiagent.trace.AssistantTrace;
import com.voltcanary.common.web.UsageDenied;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** Domain node handlers. The injected library runner owns traversal; generation stays opt-in. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class IntentOrchestration {

    public record Skills(Set<String> authorized, Set<String> capabilities) {
        public Skills {
            authorized = Set.copyOf(authorized);
            capabilities = Set.copyOf(capabilities);
        }
    }

    private final IntentTurnIntake intake;
    private final IntentTurnAuthorization authorization;
    private final IntentPlannerDecisions decisions;
    private final IntentStepInputs inputs;
    private final IntentStepPreparation preparation;
    private final IntentTurnModels models;
    private final IntentTurnJournal journal;
    private final AgentGraphRunner runner;
    private final OrchestrationPorts.QuestionChoices choices;

    public IntentPlans.State submit(
        OrchestrationPorts.Session session,
        UUID conversation,
        UUID planId,
        TurnSubmit request,
        String policyId,
        String policyVersion,
        Skills skills
    ) {
        return submit(
            session,
            conversation,
            planId,
            request,
            policyId,
            policyVersion,
            skills,
            null
        );
    }

    public IntentPlans.State submit(
        OrchestrationPorts.Session session,
        UUID conversation,
        UUID planId,
        TurnSubmit request,
        String policyId,
        String policyVersion,
        Skills skills,
        Long conversationRevision
    ) {
        var claim = intake.claim(
            session,
            conversation,
            planId,
            request,
            policyId,
            policyVersion,
            conversationRevision
        );
        if (!claim.claimed()) {
            return claim.state();
        }
        var turn = new IntentTurn(claim.token(), claim.state(), session, skills, choices);
        try (
            var trace = journal.trace(turn);
            var span = AssistantTrace.start("TURN", Map.of("planId", turn.state.planId()))
        ) {
            intake.admit(turn, request);
            run(turn, request);
            span.success(Map.of("status", turn.state.status()));
        } catch (RuntimeException failure) {
            journal.fail(turn, failure);
            if (failure instanceof UsageDenied denied) {
                throw denied;
            }
        }
        return turn.state;
    }

    private void run(IntentTurn turn, TurnSubmit request) {
        var nodes = List.of(
            node(
                turn,
                IntentTurnNode.AUTHORIZE,
                () -> authorization.authorize(turn, request),
                IntentTurnNode.PREPARE,
                IntentTurnNode.PLAN
            ),
            node(
                turn,
                IntentTurnNode.PLAN,
                () -> decisions.apply(turn, models.plan(turn), !turn.replanning),
                IntentTurnNode.PREPARE,
                IntentTurnNode.FINISH
            ),
            node(
                turn,
                IntentTurnNode.PREPARE,
                () -> inputs.prepare(turn, request),
                IntentTurnNode.STEP
            ),
            node(
                turn,
                IntentTurnNode.STEP,
                () -> models.step(turn),
                IntentTurnNode.ACCEPT,
                IntentTurnNode.FINISH
            ),
            node(
                turn,
                IntentTurnNode.ACCEPT,
                () -> models.accept(turn),
                IntentTurnNode.PLAN,
                IntentTurnNode.COMPILE,
                IntentTurnNode.FINISH
            ),
            node(
                turn,
                IntentTurnNode.COMPILE,
                () -> preparation.compile(turn),
                IntentTurnNode.REPAIR,
                IntentTurnNode.FINISH
            ),
            node(turn, IntentTurnNode.REPAIR, () -> models.repair(turn), IntentTurnNode.ACCEPT),
            new AgentGraphRunner.Node(
                IntentTurnNode.FINISH.id(),
                () -> {
                    journal.ensureCurrent(turn);
                    return AgentGraphRunner.END;
                },
                Set.of(AgentGraphRunner.END)
            )
        );
        runner.run(
            IntentTurnNode.AUTHORIZE.id(),
            nodes,
            turn.state.planId() + ":" + turn.token.requestId(),
            journal.checkpoints(turn)
        );
        if (!turn.finished) {
            throw reject("GRAPH_TURN_NOT_COMMITTED");
        }
    }

    private AgentGraphRunner.Node node(
        IntentTurn turn,
        IntentTurnNode node,
        Supplier<IntentTurnNode> action,
        IntentTurnNode... targets
    ) {
        return new AgentGraphRunner.Node(
            node.id(),
            () -> {
                journal.ensureCurrent(turn);
                return action.get().id();
            },
            Arrays.stream(targets).map(IntentTurnNode::id).collect(Collectors.toUnmodifiableSet())
        );
    }
}

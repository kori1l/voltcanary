package com.voltcanary.aiagent.orchestration.plan;

import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;

/** Asks the models and the specialist for the next answer of a turn and accepts the answer. */
@RequiredArgsConstructor
final class IntentTurnModels {

    private final OrchestrationPorts.Models models;
    private final OrchestrationPorts.Consultation consultation;
    private final IntentPlanGraph graph;
    private final IntentTurnJournal journal;

    AssistantProtocol.PlannerResponse plan(IntentTurn turn) {
        return models.plan(
            journal.input(turn, Map.of()),
            turn.session,
            turn.replanning ? turn.token.replanCallId() : turn.token.primaryCallId()
        );
    }

    IntentTurnNode step(IntentTurn turn) {
        if (
            consultation.run(
                journal.input(turn, turn.resolved),
                turn.selectedStep,
                turn.session,
                false
            )
        ) {
            turn.reply = AssistantMessages.THE_SPECIALIST_NEEDS_CLARIFICATION.text();
            return IntentTurnNode.FINISH;
        }
        journal.ensureCurrent(turn);
        turn.response = models.step(
            journal.input(turn, turn.resolved),
            turn.session,
            turn.stable("step:" + turn.selectedStep)
        );
        journal.ensureCurrent(turn);
        graph.validateStepResponse(turn.response);
        return IntentTurnNode.ACCEPT;
    }

    IntentTurnNode repair(IntentTurn turn) {
        turn.repaired = true;
        var rejected = (AssistantProtocol.StepResponsePrepared) turn.response;
        turn.response = models.repair(
            journal.input(turn, turn.resolved),
            turn.session,
            turn.stable("repair:" + turn.selectedStep),
            turn.preparationFailure.diagnostic(),
            rejected.command()
        );
        journal.ensureCurrent(turn);
        graph.validateStepResponse(turn.response);
        return IntentTurnNode.ACCEPT;
    }

    IntentTurnNode accept(IntentTurn turn) {
        var loaders =
            turn.response instanceof AssistantProtocol.StepResponseNeedContext
                ? graph
                      .skill(
                          turn.state,
                          turn.selectedStep,
                          turn.skills.authorized(),
                          turn.skills.capabilities()
                      )
                      .loaderIds()
                : Set.<String>of();
        var decision = IntentStepTransitions.accept(
            turn.state,
            turn.selectedStep,
            turn.response,
            turn.allowReplan,
            turn.repaired,
            Set.copyOf(loaders),
            () ->
                consultation.run(
                    journal.input(turn, turn.resolved),
                    turn.selectedStep,
                    turn.session,
                    true
                ),
            question -> turn.question(turn.selectedStep, question)
        );
        turn.state = decision.state();
        if (decision.reply() != null) {
            turn.reply = decision.reply();
        }
        if (decision.replan()) {
            turn.replanning = true;
            turn.allowReplan = false;
        }
        return decision.route();
    }
}

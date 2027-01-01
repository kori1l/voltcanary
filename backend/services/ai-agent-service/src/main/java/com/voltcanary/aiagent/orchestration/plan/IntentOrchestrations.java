package com.voltcanary.aiagent.orchestration.plan;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.port.AssistantTraceRecorder;
import lombok.RequiredArgsConstructor;

/** Opens the turn handling of one session, bound to the models that the session selected. */
@RequiredArgsConstructor
public final class IntentOrchestrations {

    private final IntentPlanStore store;
    private final IntentPlanGraph graph;
    private final OrchestrationPorts.Receipts receipts;
    private final IntentTurnIntake intake;
    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final AssistantTraceRecorder traces;
    private final AgentGraphRunner runner;
    private final OrchestrationPorts.QuestionChoices choices;

    public IntentOrchestration open(
        OrchestrationPorts.Models models,
        OrchestrationPorts.CommandReviews compiler,
        OrchestrationPorts.Consultation consultation
    ) {
        var journal = new IntentTurnJournal(store, runner, traces);
        var inputs = new ConfirmedInputs(receipts);
        return new IntentOrchestration(
            intake,
            new IntentTurnAuthorization(store, receipts, inputs),
            new IntentPlannerDecisions(store, graph, receipts, mapper, validator, journal),
            new IntentStepInputs(store, validator, inputs),
            new IntentStepPreparation(
                graph,
                models,
                compiler,
                receipts,
                new IntentReviewLifecycle(receipts),
                traces,
                journal
            ),
            new IntentTurnModels(models, consultation, graph, journal),
            journal,
            runner,
            choices
        );
    }
}

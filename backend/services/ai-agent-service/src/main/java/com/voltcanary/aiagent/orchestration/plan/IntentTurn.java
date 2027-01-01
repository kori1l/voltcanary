package com.voltcanary.aiagent.orchestration.plan;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.PendingQuestion;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Question;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.StepResponse;
import com.voltcanary.aiagent.port.AssistantTraceRecorder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

/** Working state of one claimed turn while the graph runs; only its thread uses it. */
final class IntentTurn {

    IntentPlans.Token token;
    IntentPlans.State state;
    final OrchestrationPorts.Session session;
    final IntentOrchestration.Skills skills;
    private final OrchestrationPorts.QuestionChoices choices;
    String selectedStep;
    boolean finished;
    String reply;
    boolean allowReplan;
    boolean replanning;
    boolean repaired;
    Map<String, JsonNode> resolved = Map.of();
    StepResponse response;
    StepPreparationFailure preparationFailure;

    IntentTurn(
        IntentPlans.Token token,
        IntentPlans.State state,
        OrchestrationPorts.Session session,
        IntentOrchestration.Skills skills,
        OrchestrationPorts.QuestionChoices choices
    ) {
        this.token = token;
        this.state = state;
        this.session = session;
        this.skills = skills;
        this.choices = choices;
    }

    UUID stable(String suffix) {
        return UUID.nameUUIDFromBytes(
            (token.requestId() + ":" + suffix).getBytes(StandardCharsets.UTF_8)
        );
    }

    PendingQuestion question(String step, Question question) {
        return new PendingQuestion(
            stable("question").toString(),
            stable("REPLY").toString(),
            step,
            state.revision() + 1,
            choices.present(question, token, step, session)
        );
    }

    AssistantTraceRecorder.Correlation correlation() {
        return new AssistantTraceRecorder.Correlation(
            session.owner(),
            state.conversationId(),
            token.messageId(),
            token.requestId(),
            token.requestId()
        );
    }
}

package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.aiagent.PlanRecoveryScenarioTest.Console;
import com.voltcanary.aiagent.conversation.ConversationRequestStatus;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** A question about stored evidence is answered in the turn that asked it. */
class ConversationReadScenarioTest {

    private static final String INTENT = "CREATE_DASHBOARD";
    private static final int MESSAGE_PAGE = 20;

    @Test
    void aReadIsAnsweredInTheSameTurnThroughItsReceipt() throws Exception {
        var f = new IntentScenarioSupport();
        f.tools.put(INTENT, AgentTool.READ_LATEST_TELEMETRY);
        var console = new Console(f, model(f));

        var answered = console.send("Is the bus moving now?", null);

        assertThat(answered.orchestration().path("status").asText()).isEqualTo(
            PlanStatus.SUCCEEDED.name()
        );
        assertThat(answered.plan().execution().status()).isEqualTo(ReviewedPlanStatus.SUCCESS);
        assertThat(answered.pendingStatus()).isEqualTo(ConversationRequestStatus.COMPLETED);
        assertThat(f.mutations.get(AgentTool.READ_LATEST_TELEMETRY)).hasValue(1);
        var texts = f.jdbc.queryForList(
            "select display_text from ai_conversation_messages where conversation_id=? order by sequence limit ?",
            String.class,
            f.conversation,
            MESSAGE_PAGE
        );
        assertThat(texts).contains(AssistantMessages.AUTOMATIC_READ.text());
        assertThat(texts).noneMatch(text ->
            text.startsWith(AssistantMessages.CONFIRMED_REVIEW.text())
        );
    }

    @Test
    void aMutationStillWaitsForTheUser() throws Exception {
        var f = new IntentScenarioSupport();
        var waiting = new Console(f, model(f)).send("Create a dashboard", null);
        assertThat(waiting.orchestration().path("status").asText()).isEqualTo(
            PlanStatus.WAITING_CONFIRMATION.name()
        );
        assertThat(f.mutations).isEmpty();
    }

    private static OrchestrationPorts.Models model(IntentScenarioSupport f) {
        return new OrchestrationPorts.Models() {
            @Override
            public AssistantProtocol.PlannerResponse plan(
                IntentPlans.ModelInput input,
                OrchestrationPorts.Session session,
                UUID call
            ) {
                return f.plan(
                    input,
                    List.of(
                        new AssistantProtocol.StepProposal(
                            "step",
                            INTENT,
                            List.of(),
                            List.of(),
                            List.of("goal")
                        )
                    )
                );
            }

            @Override
            public AssistantProtocol.StepResponse step(
                IntentPlans.ModelInput input,
                OrchestrationPorts.Session session,
                UUID call
            ) {
                return f.prepared(
                    INTENT,
                    f.mapper.valueToTree(
                        Map.of("deviceId", UUID.randomUUID().toString(), "name", "speed")
                    )
                );
            }
        };
    }
}

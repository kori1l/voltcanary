package com.voltcanary.aiagent.orchestration.plan;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ExecutionReplyTest {

    @Test
    void onlyCompletedOwnerReceiptSummariesReachThePersistedConversationReply() {
        var mapper = new ObjectMapper();
        var action = UUID.randomUUID();
        var review = new IntentPlans.Review(UUID.randomUUID(), 1, "digest", List.of(action), false);
        var measured = mapper
            .createObjectNode()
            .put("summary", "activePowerW = 0.0 W; observed 2026-12-08T00:00:00Z; stale");
        var receipt = new IntentPlans.Receipt(
            review,
            ReviewedPlanStatus.SUCCESS,
            Map.of(action, new IntentPlans.ActionReceipt(ActionExecutionStatus.SUCCESS, measured))
        );
        assertThat(ExecutionReply.render(StepStatus.SUCCEEDED, receipt)).contains(
            measured.path("summary").asText()
        );
        assertThat(
            ExecutionReply.render(
                StepStatus.UNKNOWN,
                new IntentPlans.Receipt(review, ReviewedPlanStatus.UNKNOWN, receipt.actions())
            )
        ).doesNotContain("0.0 W");
        assertThat(ExecutionReply.render(StepStatus.SUCCEEDED, null)).doesNotContain("0.0 W");
    }
}

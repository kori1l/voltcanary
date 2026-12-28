package com.voltcanary.aiagent.orchestration.plan;

import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;

/** Human output from a completed owner receipt, never from a model's execution claim. */
final class ExecutionReply {

    private static final int MAX_REPLY_CHARACTERS = 8000;

    private ExecutionReply() {}

    static String render(StepStatus status, IntentPlans.Receipt receipt) {
        var reply = new StringBuilder(AssistantMessages.STEP_RESULT.text()).append(status);
        if (
            receipt == null || receipt.status() != ReviewedPlanStatus.SUCCESS
        ) return reply.toString();
        for (var id : receipt.review().actions()) {
            var action = receipt.actions().get(id);
            if (
                action == null ||
                action.status() != ActionExecutionStatus.SUCCESS ||
                action.result() == null
            ) continue;
            var summary = action.result().path("summary");
            if (summary.isTextual() && !summary.textValue().isBlank()) {
                reply.append("\n\n").append(summary.textValue());
            }
        }
        return reply.substring(0, Math.min(reply.length(), MAX_REPLY_CHARACTERS));
    }
}

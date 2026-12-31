package com.voltcanary.aiagent.orchestration.plan;

import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;

/** Human output from a completed owner receipt, never from a model's execution claim. */
final class ExecutionReply {

    private static final int MAX_REPLY_CHARACTERS = 8000;
    private static final int SINGLE_ACTION = 1;
    private static final String REPLY_SEPARATOR = "\n\n";

    private ExecutionReply() {}

    static String render(StepStatus status, IntentPlans.Receipt receipt) {
        var reply = new StringBuilder(AssistantMessages.STEP_RESULT.text()).append(status);
        if (receipt != null && receipt.review().actions().size() > SINGLE_ACTION) {
            long created = receipt
                .actions()
                .values()
                .stream()
                .filter(action -> action.status() == ActionExecutionStatus.SUCCESS)
                .count();
            return reply
                .append(REPLY_SEPARATOR)
                .append(
                    AssistantMessages.DEVICE_GROUP_PROGRESS.text().formatted(
                        created,
                        receipt.review().actions().size()
                    )
                )
                .toString();
        }
        if (receipt == null || receipt.status() != ReviewedPlanStatus.SUCCESS) {
            return reply.toString();
        }
        for (var id : receipt.review().actions()) {
            var action = receipt.actions().get(id);
            if (
                action == null ||
                action.status() != ActionExecutionStatus.SUCCESS ||
                action.result() == null
            ) {
                continue;
            }
            var summary = action.result().path("summary");
            if (summary.isTextual() && !summary.textValue().isBlank()) {
                reply.append(REPLY_SEPARATOR).append(summary.textValue());
            }
        }
        return reply.substring(0, Math.min(reply.length(), MAX_REPLY_CHARACTERS));
    }
}

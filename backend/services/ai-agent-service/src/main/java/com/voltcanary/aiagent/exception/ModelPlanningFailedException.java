package com.voltcanary.aiagent.exception;

import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.common.business.failure.ApplicationFailure;

/** Answered with a code and a localized message, unlike other expected failures. */
public class ModelPlanningFailedException extends ApplicationFailure {

    public ModelPlanningFailedException(boolean outputLimit) {
        super(
            outputLimit ? AiAgentFailure.MODEL_OUTPUT_LIMIT : AiAgentFailure.PROVIDER_FAILED,
            outputLimit
                ? AssistantMessages.THE_MODEL_EXHAUSTED_THE_CONFIGURED_RESPONSE_BUDGET_INCREASE_MAXIMUM.text()
                : AssistantMessages.THE_MODEL_DID_NOT_PREPARE_A_VERIFIABLE_RESPONSE_YOUR.text()
        );
    }
}

package com.voltcanary.aiagent.exception;

import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.PlanningFailure;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class ModelPlanningFailedException extends ResponseStatusException {

    private final boolean outputLimit;

    public ModelPlanningFailedException(boolean outputLimit) {
        super(
            HttpStatus.BAD_GATEWAY,
            outputLimit
                ? AssistantMessages.THE_MODEL_EXHAUSTED_THE_CONFIGURED_RESPONSE_BUDGET_INCREASE_MAXIMUM.text()
                : AssistantMessages.THE_MODEL_DID_NOT_PREPARE_A_VERIFIABLE_RESPONSE_YOUR.text()
        );
        this.outputLimit = outputLimit;
    }

    public String code() {
        return outputLimit
            ? PlanningFailure.MODEL_OUTPUT_LIMIT.name()
            : PlanningFailure.PROVIDER_FAILED.name();
    }
}

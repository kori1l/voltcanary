package com.voltcanary.aiagent.llm.adapter;

import com.voltcanary.aiagent.model.PlanningFailure;

public class IncompleteModelResponseException extends IllegalArgumentException {

    public IncompleteModelResponseException() {
        super(PlanningFailure.MODEL_OUTPUT_LIMIT.name());
    }
}

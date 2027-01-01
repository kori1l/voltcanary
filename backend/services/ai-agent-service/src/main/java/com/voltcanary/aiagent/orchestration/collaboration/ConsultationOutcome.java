package com.voltcanary.aiagent.orchestration.collaboration;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Arrays;

/** Outcomes of the specialist response contract. */
enum ConsultationOutcome {
    ANSWER,
    NEED_DATA,
    DELEGATE,
    NEED_USER,
    UNSUPPORTED,
    FAILURE;

    /** Whether a specialist may ask for this outcome to continue its own task. */
    boolean extendsTask() {
        return this == NEED_DATA || this == DELEGATE;
    }

    boolean isOutcomeOf(JsonNode response) {
        return name().equals(response.path("outcome").asText());
    }

    static ConsultationOutcome of(JsonNode response) {
        return Arrays.stream(values())
            .filter(outcome -> outcome.isOutcomeOf(response))
            .findFirst()
            .orElseThrow(() -> Requirements.invalid("UNKNOWN_CONSULTATION_OUTCOME"));
    }
}

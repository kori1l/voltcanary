package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Purpose recorded by the common durable model and embedding ledger. */
public enum ModelAttemptPurpose {
    PRIMARY,
    DOMAIN_RECOVERY,
    OUTCOME_RECOVERY,
    OUTCOME_ASSESSMENT,
    FORMAT_CORRECTION,
    CONTEXT_ACQUISITION,
    CONSULTATION,
    CATALOGUE_INDEX,
    CATALOGUE_QUERY,
    KNOWLEDGE_QUERY_EMBEDDING;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ModelAttemptPurpose fromWire(String value) {
        return valueOf(value);
    }
}

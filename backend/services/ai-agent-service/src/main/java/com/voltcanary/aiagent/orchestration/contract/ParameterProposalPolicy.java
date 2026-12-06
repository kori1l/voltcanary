package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Authority required to propose a manifest parameter. */
public enum ParameterProposalPolicy {
    USER_ONLY,
    MODEL_MAY_PROPOSE,
    DOMAIN_ONLY;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ParameterProposalPolicy fromWire(String value) {
        return valueOf(value);
    }
}

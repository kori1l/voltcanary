package com.voltcanary.alert.configurable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum EvidencePolicyReviewStatus {
    RESERVED,
    PREPARED,
    APPLYING,
    UNKNOWN,
    SUCCEEDED,
    FAILED,
    EXPIRED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static EvidencePolicyReviewStatus fromWire(String value) {
        return valueOf(value);
    }
}

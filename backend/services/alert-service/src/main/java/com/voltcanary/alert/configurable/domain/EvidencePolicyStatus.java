package com.voltcanary.alert.configurable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum EvidencePolicyStatus {
    ACTIVE,
    INACTIVE;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static EvidencePolicyStatus fromWire(String value) {
        return valueOf(value);
    }
}

package com.voltcanary.device.workspace;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum ResourceSubjectKind {
    USER,
    TEAM;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ResourceSubjectKind fromWire(String value) {
        return valueOf(value);
    }
}

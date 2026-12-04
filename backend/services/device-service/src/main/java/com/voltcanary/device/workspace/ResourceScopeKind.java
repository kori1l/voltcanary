package com.voltcanary.device.workspace;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum ResourceScopeKind {
    DEVICE,
    LOCATION;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ResourceScopeKind fromWire(String value) {
        return valueOf(value);
    }
}

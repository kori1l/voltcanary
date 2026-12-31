package com.voltcanary.dashboard.contract;

import com.fasterxml.jackson.annotation.JsonValue;

/** What the console shows for one panel. */
public enum PanelStatus {
    READY("ready"),
    /** Answer to a validation request; the panel has no data. */
    VALID("valid"),
    NO_DATA("no_data"),
    NO_ACCESS("no_access"),
    UNSUPPORTED("unsupported"),
    INVALID("invalid"),
    UNAVAILABLE("unavailable");

    private final String wireValue;

    PanelStatus(String wireValue) {
        this.wireValue = wireValue;
    }

    @JsonValue
    public String wireValue() {
        return wireValue;
    }
}

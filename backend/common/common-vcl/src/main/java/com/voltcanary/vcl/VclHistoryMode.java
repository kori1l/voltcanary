package com.voltcanary.vcl;

import com.fasterxml.jackson.databind.JsonNode;

public enum VclHistoryMode {
    NONE,
    REVISIONS;

    public boolean matches(JsonNode value) {
        return value.isTextual() && name().equals(value.textValue());
    }
}

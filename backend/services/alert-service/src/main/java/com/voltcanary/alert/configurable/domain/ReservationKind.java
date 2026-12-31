package com.voltcanary.alert.configurable.domain;

import com.fasterxml.jackson.databind.JsonNode;

/** Member of the shared reservation contract that a request asks for. */
public enum ReservationKind {
    RULE,
    AUTOMATION_GRANT,
    EVIDENCE_POLICY;

    public boolean matches(JsonNode kind) {
        return name().equals(kind.textValue());
    }
}

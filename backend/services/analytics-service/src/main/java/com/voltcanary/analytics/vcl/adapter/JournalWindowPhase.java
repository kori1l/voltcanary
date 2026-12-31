package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;

/** The phase that the stored state of one journal window has reached. */
enum JournalWindowPhase {
    STAGED,
    MEASURED,
    PAUSED;

    boolean matches(JsonNode value) {
        return name().equals(value.textValue());
    }
}

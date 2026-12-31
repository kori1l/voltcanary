package com.voltcanary.aiagent.service;

import java.util.Map;

/** Explicit kind of a saved planning task; without it the message decides. */
enum PlanningTaskKind {
    DASHBOARD;

    static final String FIELD = "taskKind";

    boolean selected(Map<String, Object> input) {
        return input != null && name().equals(input.get(FIELD));
    }
}

package com.voltcanary.aiagent.domain;

import java.util.Map;

/** How much of a dashboard the current step may change without losing parts it cannot rebuild. */
public enum DashboardEditScope {
    /** The accepted review holds the composition, so every widget operation is available. */
    COMPOSITION,
    /** Only the owner's definition is known. It is saved unchanged apart from the name. */
    NAME_ONLY;

    public static final String CONTEXT_FIELD = "dashboardEditScope";

    public static DashboardEditScope of(Map<String, Object> context) {
        return NAME_ONLY.name().equals(context.get(CONTEXT_FIELD)) ? NAME_ONLY : COMPOSITION;
    }
}

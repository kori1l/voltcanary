package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.i18n.AssistantLanguage;

/** Versioned alongside DashboardOperation and its strict decoding schema. */
public final class DashboardOperationPrompt {

    private DashboardOperationPrompt() {}

    public static final String SYSTEM =
        AssistantLanguage.PROMPT_DASHBOARD_OPERATIONS_SYSTEM.value();
}

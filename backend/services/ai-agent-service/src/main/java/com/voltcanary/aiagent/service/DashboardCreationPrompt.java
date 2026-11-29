package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.i18n.AssistantLanguage;

/** Dashboard creation has one tool and an explicit distinction between current values and history. */
final class DashboardCreationPrompt {

    private DashboardCreationPrompt() {}

    static final String SYSTEM = AssistantLanguage.PROMPT_DASHBOARD_CREATION_SYSTEM.value();
}

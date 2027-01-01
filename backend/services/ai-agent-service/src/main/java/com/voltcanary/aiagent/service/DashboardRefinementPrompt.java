package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.i18n.AssistantLanguage;
import java.util.List;
import java.util.Map;

/** A refinement describes a change to an existing review, never another creation request. */
final class DashboardRefinementPrompt {

    private DashboardRefinementPrompt() {}

    static boolean applies(Map<String, Object> context) {
        return (
            context.get("previousDashboardIntent") instanceof Map<?, ?> previous &&
            previous.get("widgets") instanceof List<?> widgets &&
            !widgets.isEmpty()
        );
    }

    static String message(String original, Map<String, Object> context) {
        if (
            context.get("clarificationAnswers") instanceof List<?> answers &&
            !answers.isEmpty() &&
            answers.getLast() instanceof String latest
        ) {
            return latest;
        }
        return original;
    }

    static final String SYSTEM = AssistantLanguage.PROMPT_DASHBOARD_REFINEMENT_SYSTEM.value();
}

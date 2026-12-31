package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.domain.DashboardCompositionLimits;
import com.voltcanary.aiagent.i18n.AssistantLanguage;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Explicit naming commands outrank suggestions, even before a dashboard can be prepared. */
final class DashboardTaskName {

    private static final Pattern COMMAND = Pattern.compile(
        AssistantLanguage.PATTERN_DASHBOARD_NAMING_COMMAND.value()
    );
    private static final Pattern QUOTED_DASHBOARD = Pattern.compile(
        AssistantLanguage.PATTERN_QUOTED_DASHBOARD_NAME.value()
    );

    private DashboardTaskName() {}

    static String latest(String message, Map<String, Object> context) {
        if (
            context.get("clarificationAnswers") instanceof List<?> answers &&
            !answers.isEmpty() &&
            answers.getLast() instanceof String answer
        ) {
            return answer;
        }
        return message;
    }

    static String explicit(String message, Map<String, Object> context) {
        if (context.containsKey("previousDashboardIntent")) {
            return null;
        }
        var quoted = QUOTED_DASHBOARD.matcher(latest(message, context));
        if (quoted.find()) {
            return quoted.group(1).trim().isBlank() ? null : quoted.group(1).trim();
        }
        return standaloneCommand(latest(message, context));
    }

    static String standaloneCommand(String message) {
        var match = COMMAND.matcher(message);
        if (!match.matches()) {
            return null;
        }
        String name = match.group(1).trim();
        if (
            (name.startsWith("«") && name.endsWith("»")) ||
            (name.startsWith("\"") && name.endsWith("\""))
        ) {
            name = name.substring(1, name.length() - 1).trim();
        }
        return !name.isBlank() && name.length() <= 80 ? name : null;
    }

    /** The user, not only the model, gave this name: now, in an answer or by accepting a suggestion. */
    static boolean grounded(String message, Map<String, Object> context, String name) {
        String supplied = explicit(message, context);
        if (supplied != null) {
            return supplied.equals(name);
        }
        if (name.equals(context.get("name"))) {
            return true;
        }
        if (
            context.get("priorSuggestedValues") instanceof Map<?, ?> suggestions &&
            name.equals(suggestions.get("name"))
        ) {
            return true;
        }
        if (
            context.get("clarificationAnswers") instanceof List<?> answers && answers.contains(name)
        ) {
            return true;
        }
        String folded = message.toLowerCase(Locale.ROOT);
        String value = name.toLowerCase(Locale.ROOT);
        return (
            folded.contains("«" + value + "»") ||
            folded.contains("\"" + value + "\"") ||
            Pattern.compile(AssistantLanguage.PATTERN_NAMING_PREFIX.value() + Pattern.quote(name))
                .matcher(message)
                .find()
        );
    }

    static boolean confirmed(String message, Map<String, Object> context, String name) {
        return (
            name != null &&
            !name.isBlank() &&
            name.length() <= DashboardCompositionLimits.MAX_NAME_CHARACTERS &&
            grounded(message, context, name)
        );
    }
}

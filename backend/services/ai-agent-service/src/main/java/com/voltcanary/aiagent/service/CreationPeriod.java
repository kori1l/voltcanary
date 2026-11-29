package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.i18n.AssistantLanguage;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** Supported relative periods are normalized from explicit words, never calculated by the model. */
public final class CreationPeriod {

    private CreationPeriod() {}

    public static String explicitOrProposed(
        String message,
        String proposed,
        java.util.List<?> answers
    ) {
        for (int index = answers.size() - 1; index >= 0; index--) if (
            answers.get(index) instanceof String answer
        ) {
            String selected = explicitOrProposed(answer, null);
            if (selected != null) return selected;
        }
        return explicitOrProposed(message, proposed);
    }

    public static String explicitOrProposed(String message, String proposed) {
        Map<String, String> phrases = new LinkedHashMap<>();
        phrases.put("LAST_24_HOURS", AssistantLanguage.PATTERN_LAST_DAY.value());
        phrases.put("LAST_6_HOURS", AssistantLanguage.PATTERN_LAST_SIX_HOURS.value());
        phrases.put("LAST_1_HOUR", AssistantLanguage.PATTERN_LAST_HOUR.value());
        phrases.put("LAST_7_DAYS", AssistantLanguage.PATTERN_LAST_WEEK.value());
        phrases.put("LAST_30_DAYS", AssistantLanguage.PATTERN_LAST_MONTH.value());
        var selected = phrases
            .entrySet()
            .stream()
            .filter(entry ->
                Pattern.compile("(?iuU)" + entry.getValue())
                    .matcher(message)
                    .find()
            )
            .map(Map.Entry::getKey)
            .toList();
        if (selected.size() > 1) throw new IllegalArgumentException("Choose one relative period");
        return selected.isEmpty() ? proposed : selected.getFirst();
    }
}

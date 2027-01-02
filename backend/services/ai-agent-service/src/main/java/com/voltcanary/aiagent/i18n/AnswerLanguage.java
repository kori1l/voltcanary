package com.voltcanary.aiagent.i18n;

import com.voltcanary.common.web.PlatformLanguage;

/**
 * The language of texts that a model writes for a person. It is the language of the request, as for
 * the texts of the services, so that one answer never mixes two languages.
 */
public final class AnswerLanguage {

    private AnswerLanguage() {}

    /** @return the instructions followed by the language rule, which wins as the last one */
    public static String require(String instructions) {
        return (
            instructions +
            "\n" +
            AssistantLanguage.PROMPT_ANSWER_LANGUAGE.value().formatted(
                PlatformLanguage.current().englishName()
            )
        );
    }
}

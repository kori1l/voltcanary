package com.voltcanary.aiagent.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.common.web.PlatformLanguage;
import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.context.i18n.LocaleContextHolder;

class AnswerLanguageTest {

    @AfterEach
    void reset() {
        LocaleContextHolder.resetLocaleContext();
    }

    @ParameterizedTest
    @EnumSource(PlatformLanguage.class)
    void theLastInstructionNamesTheSelectedLanguage(PlatformLanguage language) {
        LocaleContextHolder.setLocale(Locale.forLanguageTag(language.code()));

        assertThat(AnswerLanguage.require("Plan the request."))
            .startsWith("Plan the request.\n")
            .contains("Answer language: " + language.englishName() + ".");
    }

    @Test
    void noPromptDemandsALanguageOfItsOwn() {
        assertThat(
            Stream.of(AssistantLanguage.values()).filter(text -> text.name().startsWith("PROMPT_"))
        ).noneMatch(text -> text.value().contains("Russian"));
    }
}

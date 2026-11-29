package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.aiagent.i18n.AssistantLanguage;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

class LocalizedPresentationTest {

    @Test
    void presentationLocaleDoesNotChangeRecognitionAndFallbackDoesNotUseHostLanguage() {
        Locale host = Locale.getDefault();
        try {
            LocaleContextHolder.setLocale(Locale.ENGLISH);
            String pattern = AssistantLanguage.PATTERN_LAST_DAY.value();
            assertThat(AssistantMessages.CLARIFICATION_REQUIRED.text()).isEqualTo(
                "Clarification required"
            );

            LocaleContextHolder.setLocale(Locale.forLanguageTag("ru"));
            assertThat(AssistantMessages.CLARIFICATION_REQUIRED.text()).matches(
                ".*\\p{IsCyrillic}.*"
            );
            assertThat(AssistantLanguage.PATTERN_LAST_DAY.value()).isEqualTo(pattern);

            Locale.setDefault(Locale.forLanguageTag("ru"));
            LocaleContextHolder.setLocale(Locale.GERMAN);
            assertThat(AssistantMessages.CLARIFICATION_REQUIRED.text()).isEqualTo(
                "Clarification required"
            );
            assertThat(AssistantLanguage.PATTERN_LAST_DAY.value()).isEqualTo(pattern);
        } finally {
            Locale.setDefault(host);
            LocaleContextHolder.resetLocaleContext();
        }
    }
}

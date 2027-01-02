package com.voltcanary.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.i18n.LocaleContextHolder;

class PlatformLanguageTest {

    @AfterEach
    void reset() {
        LocaleContextHolder.resetLocaleContext();
    }

    @ParameterizedTest
    @CsvSource({
        "en,ENGLISH",
        "ru,RUSSIAN",
        "es,SPANISH",
        "es-MX,SPANISH",
        "de-AT,GERMAN",
        "zh,CHINESE",
        "zh-CN,CHINESE",
        "fr,ENGLISH",
    })
    void aRegionUsesItsLanguageAndAnUnsupportedLanguageUsesEnglish(
        String requested,
        PlatformLanguage expected
    ) {
        LocaleContextHolder.setLocale(Locale.forLanguageTag(requested));

        assertThat(PlatformLanguage.current()).isEqualTo(expected);
    }

    @Test
    void workOutsideARequestUsesEnglishWhateverTheHost() {
        Locale host = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("ru"));
            assertThat(PlatformLanguage.current()).isEqualTo(PlatformLanguage.ENGLISH);
        } finally {
            Locale.setDefault(host);
        }
    }
}

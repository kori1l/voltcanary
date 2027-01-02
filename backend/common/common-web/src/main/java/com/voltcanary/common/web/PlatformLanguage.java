package com.voltcanary.common.web;

import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;

/** Languages of the platform texts; frontend/src/i18n/languages.json lists the same codes. */
public enum PlatformLanguage {
    ENGLISH("en", "English"),
    RUSSIAN("ru", "Russian"),
    SPANISH("es", "Spanish"),
    GERMAN("de", "German"),
    CHINESE("zh", "Simplified Chinese");

    private final Locale locale;
    private final String englishName;

    PlatformLanguage(String code, String englishName) {
        this.locale = Locale.forLanguageTag(code);
        this.englishName = englishName;
    }

    public String code() {
        return locale.getLanguage();
    }

    /** @return the name for instructions that are written in English */
    public String englishName() {
        return englishName;
    }

    Locale locale() {
        return locale;
    }

    /** @return the language of the locale, whatever its region, or English if it is not supported */
    public static PlatformLanguage of(Locale requested) {
        return Stream.of(values())
            .filter(language -> language.code().equals(requested.getLanguage()))
            .findFirst()
            .orElse(ENGLISH);
    }

    /** @return the language of the current request, or English outside a request */
    public static PlatformLanguage current() {
        return Optional.ofNullable(LocaleContextHolder.getLocaleContext())
            .map(LocaleContext::getLocale)
            .map(PlatformLanguage::of)
            .orElse(ENGLISH);
    }
}

package com.voltcanary.common.web;

import java.util.Locale;
import java.util.ResourceBundle;

/** UTF-8 presentation resources, with bundle defaults rather than host-locale fallback. */
public final class LocalizedMessages {

    private static final ResourceBundle.Control NO_HOST_FALLBACK =
        ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

    private LocalizedMessages() {}

    public static String text(String bundle, String key) {
        return text(bundle, key, PlatformLanguage.current());
    }

    /** For work that runs after the request, such as delivery of a message. */
    public static String text(String bundle, String key, PlatformLanguage language) {
        return ResourceBundle.getBundle(bundle, language.locale(), NO_HOST_FALLBACK).getString(key);
    }

    /** Recognition patterns and model examples are invariant data, never translated at runtime. */
    public static String invariant(String bundle, String key) {
        return ResourceBundle.getBundle(bundle, Locale.ROOT, NO_HOST_FALLBACK).getString(key);
    }
}

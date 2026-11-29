package com.voltcanary.common.test;

import java.util.Locale;
import java.util.ResourceBundle;

/** Read invariant multilingual test data independently of the machine's locale. */
public final class LanguageFixtures {

    private LanguageFixtures() {}

    public static String text(String bundle, String key) {
        return ResourceBundle.getBundle(bundle, Locale.ROOT).getString(key);
    }
}

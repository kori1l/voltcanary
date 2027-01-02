package com.voltcanary.aiagent.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.ResourceBundle;
import org.junit.jupiter.api.Test;

class AssistantLanguageTest {

    @Test
    void everyStoredKeyIsDeclaredAndStaysInItsOwnFile() {
        var stored = new HashSet<String>();
        for (var text : AssistantLanguage.values()) {
            stored.addAll(
                ResourceBundle.getBundle(text.bundle(), Locale.ROOT)
                    .keySet()
                    .stream()
                    .map(key -> text.bundle() + ":" + key)
                    .toList()
            );
        }

        assertThat(stored).containsExactlyInAnyOrderElementsOf(
            Arrays.stream(AssistantLanguage.values())
                .map(text -> text.bundle() + ":" + text.name())
                .toList()
        );
    }
}

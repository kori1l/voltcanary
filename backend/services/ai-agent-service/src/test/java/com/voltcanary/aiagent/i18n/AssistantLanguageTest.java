package com.voltcanary.aiagent.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class AssistantLanguageTest {

    /** Digest of every sorted {@code KEY=value} line of the single file that held both groups before. */
    private static final String DIGEST_BEFORE_THE_SPLIT =
        "8c403c54162e1f0ed86ae4246a4609be9ec918d6dc013d267288c0a7c59dc34d";

    @Test
    void theTwoFilesHoldExactlyTheKeysAndValuesOfTheFormerOne() {
        var values = new TreeMap<String, String>();
        for (var text : AssistantLanguage.values()) {
            values.put(text.name(), text.value());
        }
        String lines = values
            .entrySet()
            .stream()
            .map(entry -> entry.getKey() + "=" + entry.getValue() + "\n")
            .collect(Collectors.joining());

        assertThat(SkillRegistry.digest(lines)).isEqualTo(DIGEST_BEFORE_THE_SPLIT);
    }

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

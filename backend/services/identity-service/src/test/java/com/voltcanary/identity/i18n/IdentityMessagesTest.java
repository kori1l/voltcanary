package com.voltcanary.identity.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.common.web.PlatformLanguage;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class IdentityMessagesTest {

    @ParameterizedTest
    @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "ENGLISH")
    void everyLanguageHasATextForEveryMessage(PlatformLanguage language) throws IOException {
        var english = read("/identity-messages.properties");
        var translated = read("/identity-messages_" + language.code() + ".properties");
        String[] names = Stream.of(IdentityMessages.values())
            .map(Enum::name)
            .toArray(String[]::new);

        assertThat(english.stringPropertyNames()).containsExactlyInAnyOrder(names);
        assertThat(translated.stringPropertyNames()).containsExactlyInAnyOrder(names);
        assertThat(english.values()).noneMatch(text -> text.toString().isBlank());
        assertThat(translated.values()).noneMatch(text -> text.toString().isBlank());
    }

    private static Properties read(String resource) throws IOException {
        var texts = new Properties();
        try (
            var input = IdentityMessagesTest.class.getResourceAsStream(resource);
            var reader = new InputStreamReader(input, StandardCharsets.UTF_8)
        ) {
            texts.load(reader);
        }
        return texts;
    }
}

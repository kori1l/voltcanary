package com.voltcanary.identity.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class IdentityMessagesTest {

    @Test
    void bothLanguagesHaveATextForEveryMessage() throws IOException {
        var english = read("/identity-messages.properties");
        var russian = read("/identity-messages_ru.properties");
        String[] names = Stream.of(IdentityMessages.values())
            .map(Enum::name)
            .toArray(String[]::new);

        assertThat(english.stringPropertyNames()).containsExactlyInAnyOrder(names);
        assertThat(russian.stringPropertyNames()).containsExactlyInAnyOrder(names);
        assertThat(english.values()).noneMatch(text -> text.toString().isBlank());
        assertThat(russian.values()).noneMatch(text -> text.toString().isBlank());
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

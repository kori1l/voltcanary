package com.voltcanary.device.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.common.web.PlatformLanguage;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class DeviceMessagesTest {

    private static final Pattern ARGUMENT = Pattern.compile("\\{\\d}");

    @ParameterizedTest
    @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "ENGLISH")
    void everyLanguageHasATextForEveryMessage(PlatformLanguage language) throws IOException {
        var english = read("/device-messages.properties");
        var translated = read("/device-messages_" + language.code() + ".properties");
        String[] names = Stream.of(DeviceMessages.values()).map(Enum::name).toArray(String[]::new);

        assertThat(english.stringPropertyNames()).containsExactlyInAnyOrder(names);
        assertThat(translated.stringPropertyNames()).containsExactlyInAnyOrder(names);
        assertThat(english.values()).noneMatch(text -> text.toString().isBlank());
        assertThat(translated.values()).noneMatch(text -> text.toString().isBlank());
        for (String name : names) {
            assertThat(arguments(translated.getProperty(name)))
                .as(name)
                .isEqualTo(arguments(english.getProperty(name)));
        }
    }

    private static Set<String> arguments(String text) {
        return ARGUMENT.matcher(text).results().map(MatchResult::group).collect(Collectors.toSet());
    }

    private static Properties read(String resource) throws IOException {
        var texts = new Properties();
        try (
            var input = DeviceMessagesTest.class.getResourceAsStream(resource);
            var reader = new InputStreamReader(input, StandardCharsets.UTF_8)
        ) {
            texts.load(reader);
        }
        return texts;
    }
}

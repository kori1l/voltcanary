package com.voltcanary.alert.notification.provider;

import java.util.Arrays;
import java.util.Optional;

/** Text formats of the Telegram API, written as the API expects them. */
enum TelegramParseMode {
    MARKDOWN("Markdown"),
    MARKDOWN_V2("MarkdownV2"),
    HTML("HTML");

    private final String wireName;

    TelegramParseMode(String wireName) {
        this.wireName = wireName;
    }

    String wireName() {
        return wireName;
    }

    static Optional<TelegramParseMode> parse(String value) {
        String trimmed = value.trim();
        return Arrays.stream(values())
            .filter(mode -> mode.wireName.equalsIgnoreCase(trimmed))
            .findFirst();
    }
}

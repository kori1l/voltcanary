package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;

/** Names and state of the company's channels. Addresses and credentials never leave the owner. */
final class AlertRecipients {

    static final String CONTEXT_KEY = "notificationChannelChoices";

    record Recipient(UUID id, String name, boolean enabled) {}

    private AlertRecipients() {}

    static List<Recipient> read(JsonNode channels) {
        if (channels == null || !channels.isArray()) {
            throw new IllegalStateException("Notification channels are unavailable");
        }
        return StreamSupport.stream(channels.spliterator(), false)
            .map(channel ->
                new Recipient(
                    UUID.fromString(channel.path("id").asText()),
                    channel.path("name").asText(),
                    channel.path("enabled").asBoolean()
                )
            )
            .toList();
    }

    static List<Map<String, Object>> choices(List<Recipient> recipients) {
        return recipients
            .stream()
            .map(recipient ->
                Map.<String, Object>of(
                    "id",
                    recipient.id().toString(),
                    "name",
                    recipient.name(),
                    "enabled",
                    recipient.enabled()
                )
            )
            .toList();
    }
}

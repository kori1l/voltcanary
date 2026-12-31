package com.voltcanary.alert.notification.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.alert.notification.domain.NotificationAttempt;
import com.voltcanary.alert.notification.domain.NotificationChannel;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Reads the JSON that channels and test attempts are stored with. Unreadable text is empty. */
@Component
@RequiredArgsConstructor
class NotificationPayloads {

    private static final TypeReference<Map<String, Object>> CONFIG_TYPE = new TypeReference<>() {};

    private final ObjectMapper objectMapper;

    Map<String, Object> channelConfig(NotificationChannel channel) {
        return read(channel.getConfigJson());
    }

    Map<String, Object> testSample(NotificationAttempt attempt) {
        return read(attempt.getRequestPayloadJson());
    }

    private Map<String, Object> read(String json) {
        try {
            return objectMapper.readValue(
                json == null || json.isBlank() ? "{}" : json,
                CONFIG_TYPE
            );
        } catch (JsonProcessingException exception) {
            return Map.of();
        }
    }
}

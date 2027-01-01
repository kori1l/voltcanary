package com.voltcanary.device.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.device.repository.DeviceOutboxRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DeviceOutboxService {

    private final DeviceOutboxRepository outbox;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public void enqueue(String eventKey, String topic, String messageKey, Object payload) {
        outbox.insertIfAbsent(eventKey, topic, messageKey, writeJson(payload), clock.instant());
    }

    private String writeJson(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Failed to write device outbox payload", exception);
        }
    }
}

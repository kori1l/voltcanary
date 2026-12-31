package com.voltcanary.device.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.business.outbox.EventOutboxStatus;
import com.voltcanary.common.web.EventOutboxPolicy;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DeviceOutboxService {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public void enqueue(String eventKey, String topic, String messageKey, Object payload) {
        Instant now = clock.instant();
        com.voltcanary.common.web.JdbcInsertIfAbsent.insert(
            jdbcTemplate,
            "device_event_outbox",
            java.util.List.of(
                "id",
                "event_key",
                "topic",
                "message_key",
                "payload_json",
                "status",
                "attempts",
                "next_attempt_at",
                "created_at"
            ),
            java.util.List.of("event_key"),
            UUID.randomUUID(),
            eventKey,
            topic,
            messageKey,
            writeJson(payload),
            EventOutboxStatus.PENDING.name(),
            EventOutboxPolicy.INITIAL_ATTEMPTS,
            Timestamp.from(now),
            Timestamp.from(now)
        );
    }

    private String writeJson(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Failed to write device outbox payload", exception);
        }
    }
}

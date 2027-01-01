package com.voltcanary.device.repository;

import com.voltcanary.common.business.outbox.EventOutboxStatus;
import com.voltcanary.common.web.EventOutboxPolicy;
import com.voltcanary.common.web.JdbcInsertIfAbsent;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class DeviceOutboxRepository {

    private final JdbcTemplate jdbc;

    /** An event with a known key is stored once. */
    public void insertIfAbsent(
        String eventKey,
        String topic,
        String messageKey,
        String payloadJson,
        Instant now
    ) {
        JdbcInsertIfAbsent.insert(
            jdbc,
            "device_event_outbox",
            List.of(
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
            List.of("event_key"),
            UUID.randomUUID(),
            eventKey,
            topic,
            messageKey,
            payloadJson,
            EventOutboxStatus.PENDING.name(),
            EventOutboxPolicy.INITIAL_ATTEMPTS,
            Timestamp.from(now),
            Timestamp.from(now)
        );
    }
}

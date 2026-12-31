package com.voltcanary.identity.repository;

import com.voltcanary.common.business.outbox.EventOutboxStatus;
import com.voltcanary.common.web.EventOutboxPolicy;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class IdentityOutboxRepository {

    private final JdbcTemplate jdbc;

    public void insert(UUID id, String topic, String messageKey, String payloadJson, Instant now) {
        jdbc.update(
            """
            insert into identity_event_outbox
                (id, event_key, topic, message_key, payload_json, status, attempts, next_attempt_at, created_at)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            id,
            topic + ":" + id,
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

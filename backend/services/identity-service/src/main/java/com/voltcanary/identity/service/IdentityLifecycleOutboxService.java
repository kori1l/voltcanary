package com.voltcanary.identity.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.business.outbox.EventOutboxStatus;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.events.identity.IdentityAccountLifecycleEvent;
import com.voltcanary.common.events.identity.UserStatus;
import com.voltcanary.common.web.EventOutboxPolicy;
import com.voltcanary.identity.domain.User;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class IdentityLifecycleOutboxService {

    public static final String TOPIC = "identity.account-lifecycle.v1";

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public void enqueueAccountLifecycle(User user) {
        Instant now = Instant.now();
        UUID eventId = UUID.randomUUID();
        IdentityAccountLifecycleEvent event = new IdentityAccountLifecycleEvent(
            eventId,
            "v1",
            user.getId(),
            user.getEmail(),
            IdentityAccountProjection.status(user.getStatus()),
            now,
            null,
            "identity-service",
            user.getId()
        );
        jdbcTemplate.update(
            """
            insert into identity_event_outbox
                (id, event_key, topic, message_key, payload_json, status, attempts, next_attempt_at, created_at)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            eventId,
            TOPIC + ":" + eventId,
            TOPIC,
            user.getId().toString(),
            payload(event),
            EventOutboxStatus.PENDING.name(),
            EventOutboxPolicy.INITIAL_ATTEMPTS,
            Timestamp.from(now),
            Timestamp.from(now)
        );
    }

    private String payload(IdentityAccountLifecycleEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                "Failed to serialize identity lifecycle event",
                exception
            );
        }
    }
}

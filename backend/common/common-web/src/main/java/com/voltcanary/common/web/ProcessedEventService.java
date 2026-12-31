package com.voltcanary.common.web;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Remembers handled events, so a redelivered event is processed once. */
public class ProcessedEventService {

    private static final int INSERTED = 1;

    private final JdbcTemplate jdbcTemplate;

    public ProcessedEventService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public boolean markIfNew(String sourceName, UUID eventId) {
        if (eventId == null) {
            return true;
        }
        return (
            JdbcInsertIfAbsent.insert(
                jdbcTemplate,
                "processed_events",
                List.of("id", "source_name", "event_id", "processed_at"),
                List.of("source_name", "event_id"),
                UUID.randomUUID(),
                sourceName,
                eventId,
                Timestamp.from(Instant.now())
            ) == INSERTED
        );
    }
}

package com.voltcanary.analytics.repository;

import java.sql.Timestamp;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class AnalyticsRetentionRepository {

    private final JdbcTemplate jdbc;

    public void deleteBefore(RetainedHistory history, Instant before) {
        jdbc.update(history.deleteStatement(), Timestamp.from(before));
    }

    /** Events that still wait for their publication are kept at any age. */
    public void deleteFinishedEventsBefore(Instant before) {
        jdbc.update(
            "DELETE FROM analytics_event_outbox WHERE status IN ('PUBLISHED', 'FAILED') AND created_at < ?",
            Timestamp.from(before)
        );
    }
}

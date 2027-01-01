package com.voltcanary.analytics.repository;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** How far the maintenance changes of device-service are already copied. */
@Repository
@RequiredArgsConstructor
public class MaintenanceCheckpointRepository {

    public enum Feed {
        WINDOWS("device-service-maintenance"),
        OUTCOMES("device-service-maintenance-outcomes");

        private final String sourceName;

        Feed(String sourceName) {
            this.sourceName = sourceName;
        }
    }

    /** The last change that was applied; several changes can share one time. */
    public record Cursor(Instant at, UUID id) {
        private static final Cursor START = new Cursor(Instant.EPOCH, null);
    }

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public Cursor find(Feed feed) {
        return jdbc
            .query(
                "select checkpoint_at, checkpoint_id from maintenance_projection_checkpoints where source_name=?",
                (rs, index) ->
                    new Cursor(rs.getTimestamp(1).toInstant(), rs.getObject(2, UUID.class)),
                feed.sourceName
            )
            .stream()
            .findFirst()
            .orElse(Cursor.START);
    }

    public void save(Feed feed, Cursor cursor) {
        Timestamp now = Timestamp.from(clock.instant());
        int updated = jdbc.update(
            "update maintenance_projection_checkpoints set checkpoint_at=?, checkpoint_id=?, updated_at=? where source_name=?",
            Timestamp.from(cursor.at()),
            cursor.id(),
            now,
            feed.sourceName
        );
        if (updated == 0) {
            jdbc.update(
                "insert into maintenance_projection_checkpoints(source_name, checkpoint_at, checkpoint_id, updated_at) values(?,?,?,?)",
                feed.sourceName,
                Timestamp.from(cursor.at()),
                cursor.id(),
                now
            );
        }
    }
}

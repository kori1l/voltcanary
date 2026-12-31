package com.voltcanary.alert.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Position up to which the maintenance windows of an owner have been read. */
@Repository
@RequiredArgsConstructor
public class MaintenanceCheckpointRepository {

    public record Cursor(Instant at, UUID id) {}

    private final JdbcTemplate jdbc;

    public Optional<Cursor> find(String source) {
        return jdbc
            .query(
                "select checkpoint_at, checkpoint_id from maintenance_projection_checkpoints where source_name=?",
                (rs, index) ->
                    new Cursor(rs.getTimestamp(1).toInstant(), rs.getObject(2, UUID.class)),
                source
            )
            .stream()
            .findFirst();
    }

    public void save(String source, Cursor cursor, Instant updatedAt) {
        int updated = jdbc.update(
            "update maintenance_projection_checkpoints set checkpoint_at=?, checkpoint_id=?, updated_at=? where source_name=?",
            Timestamp.from(cursor.at()),
            cursor.id(),
            Timestamp.from(updatedAt),
            source
        );
        if (updated == 0) {
            jdbc.update(
                "insert into maintenance_projection_checkpoints(source_name, checkpoint_at, checkpoint_id, updated_at) values(?,?,?,?)",
                source,
                Timestamp.from(cursor.at()),
                cursor.id(),
                Timestamp.from(updatedAt)
            );
        }
    }
}

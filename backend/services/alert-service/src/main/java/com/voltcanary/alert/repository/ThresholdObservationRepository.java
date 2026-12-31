package com.voltcanary.alert.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** The caller holds the owning alert rule lock through the lifecycle write. */
@Repository
@RequiredArgsConstructor
public class ThresholdObservationRepository {

    private final JdbcTemplate jdbc;

    public record Cursor(int version, Instant at, UUID active) {}

    public Cursor read(UUID rule) {
        return jdbc
            .query(
                "select rule_version, observed_at, active_alert_id from threshold_observations where rule_id=?",
                (row, index) ->
                    new Cursor(
                        row.getInt(1),
                        row.getTimestamp(2).toInstant(),
                        row.getObject(3, UUID.class)
                    ),
                rule
            )
            .stream()
            .findFirst()
            .orElse(null);
    }

    public void save(UUID rule, Cursor cursor) {
        var at = Timestamp.from(cursor.at());
        if (
            jdbc.update(
                "update threshold_observations set rule_version=?, observed_at=?, active_alert_id=? where rule_id=?",
                cursor.version(),
                at,
                cursor.active(),
                rule
            ) == 0
        ) {
            jdbc.update(
                "insert into threshold_observations(rule_id,rule_version,observed_at,active_alert_id) values (?,?,?,?)",
                rule,
                cursor.version(),
                at,
                cursor.active()
            );
        }
    }
}

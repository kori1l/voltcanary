package com.voltcanary.telemetry.variable;

import com.voltcanary.common.web.JdbcDeviceFence;
import com.voltcanary.telemetry.config.VariableProcessingProperties;
import com.voltcanary.telemetry.variable.domain.PendingVariableEventStatus;
import com.voltcanary.telemetry.variable.domain.VariableParkingReason;
import com.voltcanary.telemetry.variable.domain.VariablePendingPolicy;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Joins the handler transaction; the guard makes pending capacity atomic across partitions. */
@Repository
@RequiredArgsConstructor
public class ConfiguredTelemetryStore {

    public record ParkedEvent(String payload, int attempts, PendingVariableEventStatus status) {}

    private final JdbcTemplate jdbc;
    private final JdbcDeviceFence fence;
    private final VariableProcessingProperties properties;
    private final Clock clock;

    public boolean writable(UUID device) {
        return device == null || fence.writable(device);
    }

    public boolean hasMeasurement(UUID device, String source, Instant recordedAt) {
        return Boolean.TRUE.equals(
            jdbc.queryForObject(
                """
                select exists(select 1 from telemetry.measurements
                where device_id=? and source_id=? and recorded_at=?)
                """,
                Boolean.class,
                device,
                source,
                Timestamp.from(recordedAt)
            )
        );
    }

    public void processed(UUID event) {
        finish(event, PendingVariableEventStatus.PROCESSED);
    }

    public void deadLettered(UUID event) {
        finish(event, PendingVariableEventStatus.DLQ);
    }

    private void finish(UUID event, PendingVariableEventStatus status) {
        jdbc.update(
            "update variable_pending_events set status=?,updated_at=? where event_id=?",
            status.name(),
            Timestamp.from(clock.instant()),
            event
        );
    }

    public void attempted(UUID event) {
        jdbc.update(
            "update variable_pending_events set attempts=attempts+1,updated_at=? where event_id=?",
            Timestamp.from(clock.instant()),
            event
        );
    }

    public List<UUID> pending(int limit) {
        return jdbc.query(
            "select event_id from variable_pending_events where status=? order by updated_at,event_id limit ?",
            (row, index) -> row.getObject(1, UUID.class),
            PendingVariableEventStatus.PENDING.name(),
            limit
        );
    }

    public Optional<ParkedEvent> lockParked(UUID event) {
        return jdbc
            .query(
                "select payload_json,attempts,status from variable_pending_events where event_id=? for update",
                (row, index) ->
                    new ParkedEvent(
                        row.getString("payload_json"),
                        row.getInt("attempts"),
                        PendingVariableEventStatus.valueOf(row.getString("status"))
                    ),
                event
            )
            .stream()
            .findFirst();
    }

    public void park(UUID event, String payload, VariableParkingReason reason) {
        jdbc.queryForObject(
            "select id from variable_pending_capacity_guard where id=? for update",
            Integer.class,
            VariablePendingPolicy.CAPACITY_GUARD_ID
        );
        if (
            jdbc.queryForObject(
                "select count(*) from variable_pending_events where event_id=?",
                Integer.class,
                event
            ) > 0
        ) {
            return;
        }
        if (
            jdbc.queryForObject(
                "select count(*) from variable_pending_events where status=?",
                Integer.class,
                PendingVariableEventStatus.PENDING.name()
            ) >= properties.getPendingEventCapacity()
        ) {
            throw new IllegalStateException(
                "Variable pending event capacity exceeded; retry required"
            );
        }
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.update(
            """
            insert into variable_pending_events(event_id,payload_json,attempts,status,diagnostic,created_at,updated_at)
            values(?,?,?,?,?,?,?)
            """,
            event,
            payload,
            VariablePendingPolicy.INITIAL_ATTEMPTS,
            PendingVariableEventStatus.PENDING.name(),
            reason.name(),
            now,
            now
        );
    }
}

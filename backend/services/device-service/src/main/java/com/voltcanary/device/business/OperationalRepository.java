package com.voltcanary.device.business;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.business.OperatingSchedule;
import com.voltcanary.common.business.OperationalFact;
import com.voltcanary.common.business.OperationalFactCompleteness;
import com.voltcanary.common.business.OperationalFactKind;
import java.io.IOException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class OperationalRepository {

    static final int MAX_FACTS_PER_READ = 500;
    static final int MAX_SCHEDULE_REVISIONS = 100;

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public void lock(UUID account) {
        jdbc.query(
            "SELECT id FROM accounts WHERE id=? FOR UPDATE",
            (r, i) -> r.getObject("id", UUID.class),
            account
        );
    }

    public boolean sourceOwned(UUID device, UUID source) {
        return Boolean.TRUE.equals(
            jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM data_sources WHERE device_id=? AND id=?)",
                Boolean.class,
                device,
                source
            )
        );
    }

    /** The current revision of the facts that touch the interval; one fact more than allowed shows an overflow. */
    public List<OperationalFact> facts(
        UUID account,
        Collection<UUID> devices,
        Instant from,
        Instant to
    ) {
        if (devices.isEmpty()) {
            return List.of();
        }
        List<Object> arguments = new ArrayList<>(List.of(account));
        arguments.addAll(devices);
        arguments.addAll(List.of(Timestamp.from(to), Timestamp.from(from), MAX_FACTS_PER_READ + 1));
        return jdbc.query(
            "SELECT f.* FROM operational_fact_revisions f WHERE account_id=? AND device_id IN (" +
                placeholders(devices) +
                ") AND start_at<? AND (end_at IS NULL OR end_at>?) AND version=(SELECT max(version) FROM operational_fact_revisions v WHERE v.event_id=f.event_id) ORDER BY start_at,event_id LIMIT ?",
            (r, i) ->
                new OperationalFact(
                    r.getObject("event_id", UUID.class),
                    r.getInt("version"),
                    r.getObject("device_id", UUID.class),
                    r.getObject("source_id", UUID.class),
                    r.getString("source_event_id"),
                    OperationalFactKind.valueOf(r.getString("kind")),
                    OperationalFactCompleteness.valueOf(r.getString("completeness")),
                    r.getTimestamp("start_at").toInstant(),
                    r.getTimestamp("end_at") == null ? null : r.getTimestamp("end_at").toInstant(),
                    r.getString("reason"),
                    r.getString("evidence")
                ),
            arguments.toArray()
        );
    }

    public OperationalFact bySource(UUID account, UUID source, String event) {
        var results = jdbc.query(
            "SELECT * FROM operational_fact_revisions WHERE account_id=? AND source_id=? AND source_event_id=? ORDER BY version DESC LIMIT 1",
            (r, i) ->
                new OperationalFact(
                    r.getObject("event_id", UUID.class),
                    r.getInt("version"),
                    r.getObject("device_id", UUID.class),
                    source,
                    event,
                    OperationalFactKind.valueOf(r.getString("kind")),
                    OperationalFactCompleteness.valueOf(r.getString("completeness")),
                    r.getTimestamp("start_at").toInstant(),
                    r.getTimestamp("end_at") == null ? null : r.getTimestamp("end_at").toInstant(),
                    r.getString("reason"),
                    r.getString("evidence")
                ),
            account,
            source,
            event
        );
        return results.isEmpty() ? null : results.getFirst();
    }

    public void append(UUID account, UUID actor, OperationalFact fact) {
        jdbc.update(
            "INSERT INTO operational_fact_revisions(event_id,version,account_id,device_id,source_id,source_event_id,kind,completeness,start_at,end_at,reason,evidence,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
            fact.eventId(),
            fact.version(),
            account,
            fact.deviceId(),
            fact.sourceId(),
            fact.sourceEventId(),
            fact.kind().name(),
            fact.completeness().name(),
            Timestamp.from(fact.startAt()),
            fact.endAt() == null ? null : Timestamp.from(fact.endAt()),
            fact.reason(),
            fact.evidence(),
            actor
        );
    }

    /** Every revision; a device keeps at most {@link #MAX_SCHEDULE_REVISIONS} of them. */
    public List<OperatingSchedule> schedules(UUID account, Collection<UUID> devices) {
        if (devices.isEmpty()) {
            return List.of();
        }
        List<Object> arguments = new ArrayList<>(List.of(account));
        arguments.addAll(devices);
        arguments.add(devices.size() * (MAX_SCHEDULE_REVISIONS + 1));
        return jdbc.query(
            "SELECT * FROM operating_schedule_revisions WHERE account_id=? AND device_id IN (" +
                placeholders(devices) +
                ") ORDER BY schedule_id,version LIMIT ?",
            (r, i) ->
                new OperatingSchedule(
                    r.getObject("schedule_id", UUID.class),
                    r.getInt("version"),
                    r.getObject("device_id", UUID.class),
                    r.getString("timezone"),
                    r.getTimestamp("effective_from").toInstant(),
                    r.getTimestamp("effective_to").toInstant(),
                    decode(r.getString("week_slots"), OperatingSchedule.Slot.class),
                    decode(r.getString("holidays"), LocalDate.class),
                    r.getString("reason")
                ),
            arguments.toArray()
        );
    }

    public void append(UUID account, UUID actor, OperatingSchedule schedule) {
        jdbc.update(
            "INSERT INTO operating_schedule_revisions(schedule_id,version,account_id,device_id,timezone,effective_from,effective_to,week_slots,holidays,reason,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
            schedule.scheduleId(),
            schedule.version(),
            account,
            schedule.deviceId(),
            schedule.timezone(),
            Timestamp.from(schedule.effectiveFrom()),
            Timestamp.from(schedule.effectiveTo()),
            encode(schedule.weekSlots()),
            encode(schedule.holidays()),
            schedule.reason(),
            actor
        );
    }

    private static String placeholders(Collection<UUID> values) {
        return String.join(",", Collections.nCopies(values.size(), "?"));
    }

    private String encode(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (IOException bad) {
            throw new IllegalArgumentException("Invalid operational fact", bad);
        }
    }

    private <T> List<T> decode(String json, Class<T> type) {
        try {
            return mapper.readerForListOf(type).readValue(json);
        } catch (IOException bad) {
            throw new IllegalArgumentException("Invalid stored operating schedule", bad);
        }
    }
}

package com.voltcanary.analytics.variable;

import com.voltcanary.analytics.dto.AlertRuleSnapshot;
import com.voltcanary.common.events.telemetry.MeasurementsAcceptedEvent;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Last match of every rule and source, and the result of every evaluated event. */
@Repository
@RequiredArgsConstructor
class VariableRuleStateRepository {

    private final JdbcTemplate jdbc;

    /**
     * Locks the state of a rule for one source until the transaction ends. The caller must hold the
     * device fence, so two workers cannot create the same row.
     *
     * @return time of the last match, or null when the rule did not match yet
     */
    Instant lock(UUID rule, UUID source) {
        if (
            jdbc.queryForObject(
                "select count(*) from variable_rule_state where rule_id=? and source_id=?",
                Integer.class,
                rule,
                source
            ) == 0
        ) {
            jdbc.update(
                "insert into variable_rule_state(rule_id,source_id) values(?,?)",
                rule,
                source
            );
        }
        Timestamp lastMatchedAt = jdbc.queryForObject(
            "select last_matched_at from variable_rule_state where rule_id=? and source_id=? for update",
            Timestamp.class,
            rule,
            source
        );
        return lastMatchedAt == null ? null : lastMatchedAt.toInstant();
    }

    boolean evaluated(UUID evaluation) {
        return (
            jdbc.queryForObject(
                "select count(*) from variable_rule_evaluations where id=?",
                Integer.class,
                evaluation
            ) > 0
        );
    }

    void matched(UUID rule, UUID source, Instant recordedAt) {
        jdbc.update(
            "update variable_rule_state set last_matched_at=? where rule_id=? and source_id=?",
            Timestamp.from(recordedAt),
            rule,
            source
        );
    }

    void save(
        UUID evaluation,
        MeasurementsAcceptedEvent event,
        AlertRuleSnapshot rule,
        MeasurementsAcceptedEvent.Measurement measurement,
        VariableRuleOutcome outcome,
        Instant createdAt
    ) {
        jdbc.update(
            """
            insert into variable_rule_evaluations
            (id,event_id,rule_id,rule_version,source_id,variable_id,variable_revision,lineage_id,recorded_at,status,created_at)
            values(?,?,?,?,?,?,?,?,?,?,?)
            """,
            evaluation,
            event.eventId(),
            rule.id(),
            rule.version(),
            event.dataSourceId(),
            measurement.variableId(),
            measurement.revision(),
            measurement.lineageId(),
            Timestamp.from(event.recordedAt()),
            outcome.name(),
            Timestamp.from(createdAt)
        );
    }
}

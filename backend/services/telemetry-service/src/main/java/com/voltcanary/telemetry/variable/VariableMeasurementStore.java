package com.voltcanary.telemetry.variable;

import com.voltcanary.common.events.device.SourceProcessingConfigEvent;
import com.voltcanary.common.events.telemetry.MeasurementEligibility;
import com.voltcanary.common.events.telemetry.TelemetryReceivedEvent;
import com.voltcanary.telemetry.variable.domain.VariableEvaluationStatus;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Lineage of computed measurements and the events that already produced it. */
@Repository
@RequiredArgsConstructor
public class VariableMeasurementStore {

    /** @param inputsJson the exact inputs of the evaluation */
    public record Lineage(
        UUID id,
        SourceProcessingConfigEvent.Binding binding,
        String metricToken,
        String inputsJson,
        VariableEvaluationStatus status
    ) {}

    private static final String INSERT_LINEAGE = """
    insert into variable_measurement_lineage
    (id,source_event_id,account_id,device_id,data_source_id,external_source_id,variable_id,
     revision,bundle_generation,bundle_digest,evaluator_version,metric_token,unit,
     recorded_at,received_at,input_snapshot_json,status,eligibility)
    values(?,?,?,?,?,?,?,?,?,?,'v1',?,?,?,?,?,?,?)
    """;

    private final JdbcTemplate jdbc;
    private final Clock clock;

    /** Serializes all processing of the source until the transaction ends. */
    public void lockSource(UUID source) {
        jdbc.queryForObject(
            "select source_id from variable_source_locks where source_id=? for update",
            UUID.class,
            source
        );
    }

    public boolean processed(UUID event) {
        return (
            jdbc.queryForObject(
                "select count(*) from processed_variable_events where event_id=?",
                Integer.class,
                event
            ) > 0
        );
    }

    public void markProcessed(UUID event, UUID source) {
        jdbc.update(
            "insert into processed_variable_events(event_id,data_source_id,processed_at) values(?,?,?)",
            event,
            source,
            Timestamp.from(clock.instant())
        );
    }

    public void insertLineages(
        TelemetryReceivedEvent event,
        SourceProcessingConfigEvent bundle,
        MeasurementEligibility eligibility,
        List<Lineage> lineages
    ) {
        if (lineages.isEmpty()) {
            return;
        }
        jdbc.batchUpdate(
            INSERT_LINEAGE,
            lineages
                .stream()
                .map(lineage -> new Object[] {
                    lineage.id(),
                    event.eventId(),
                    event.accountId(),
                    event.deviceId(),
                    bundle.dataSourceId(),
                    event.sourceId(),
                    lineage.binding().contract().variableId(),
                    lineage.binding().contract().revision(),
                    bundle.generation(),
                    bundle.digest(),
                    lineage.metricToken(),
                    lineage.binding().contract().unit().symbol(),
                    Timestamp.from(event.timestamp()),
                    Timestamp.from(event.receivedAt()),
                    lineage.inputsJson(),
                    lineage.status().name(),
                    eligibility.name(),
                })
                .toList()
        );
    }
}

package com.voltcanary.telemetry.variable;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.events.device.SourceProcessingConfigEvent;
import com.voltcanary.common.events.telemetry.ProcessingContext;
import com.voltcanary.common.web.JdbcDeviceFence;
import com.voltcanary.telemetry.variable.domain.VariableMetricToken;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class ProcessingBundles {

    private final JdbcDeviceFence fence;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    @Transactional
    public void apply(SourceProcessingConfigEvent event) {
        if (
            event == null ||
            event.dataSourceId() == null ||
            event.accountId() == null ||
            event.deviceId() == null ||
            event.generation() < 1 ||
            event.digest() == null ||
            !event.digest().matches(SourceProcessingConfigEvent.DIGEST_PATTERN) ||
            event.bindings().size() > SourceProcessingConfigEvent.MAX_BINDINGS
        ) throw new IllegalArgumentException("Invalid processing bundle");
        if (!fence.writable(event.deviceId())) return;
        var existing = jdbc.query(
            "select digest from variable_processing_bundles where source_id=? and generation=?",
            (row, index) -> row.getString(1),
            event.dataSourceId(),
            event.generation()
        );
        if (!existing.isEmpty()) {
            if (!existing.getFirst().equals(event.digest())) throw new IllegalArgumentException(
                "Conflicting processing digest"
            );
            return;
        }
        if (
            jdbc.queryForObject(
                "select count(*) from variable_source_locks where source_id=?",
                Integer.class,
                event.dataSourceId()
            ) == 0
        ) {
            jdbc.update(
                "insert into variable_source_locks(source_id) values(?)",
                event.dataSourceId()
            );
        }
        jdbc.queryForObject(
            "select source_id from variable_source_locks where source_id=? for update",
            java.util.UUID.class,
            event.dataSourceId()
        );
        jdbc.update(
            """
            insert into variable_processing_bundles(source_id,generation,digest,account_id,device_id,bundle_json)
            values(?,?,?,?,?,?)
            """,
            event.dataSourceId(),
            event.generation(),
            event.digest(),
            event.accountId(),
            event.deviceId(),
            json(event)
        );
        projectCatalogue(event);
    }

    private void projectCatalogue(SourceProcessingConfigEvent event) {
        long latest = jdbc.queryForObject(
            "select max(generation) from variable_processing_bundles where source_id=?",
            Long.class,
            event.dataSourceId()
        );
        if (latest != event.generation()) return;
        jdbc.update(
            "update variable_series_catalog set enabled=false,generation=? where data_source_id=?",
            event.generation(),
            event.dataSourceId()
        );
        var contracts = event
            .bindings()
            .stream()
            .map(SourceProcessingConfigEvent.Binding::contract)
            .toList();
        jdbc.batchUpdate(
            "delete from variable_series_catalog where data_source_id=? and variable_id=?",
            contracts
                .stream()
                .map(contract -> new Object[] { event.dataSourceId(), contract.variableId() })
                .toList()
        );
        jdbc.batchUpdate(
            """
            insert into variable_series_catalog
            (data_source_id,variable_id,account_id,device_id,external_source_id,variable_key,label,origin,unit,
             revision,generation,enabled,metric_token) values(?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,
            contracts
                .stream()
                .map(contract -> new Object[] {
                    event.dataSourceId(),
                    contract.variableId(),
                    event.accountId(),
                    event.deviceId(),
                    event.sourceId(),
                    contract.key(),
                    contract.label(),
                    contract.origin().name(),
                    contract.unit().symbol(),
                    contract.revision(),
                    event.generation(),
                    event.enabled(),
                    VariableMetricToken.of(contract.variableId()),
                })
                .toList()
        );
    }

    public Optional<SourceProcessingConfigEvent> find(ProcessingContext context) {
        return jdbc
            .query(
                "select bundle_json,digest from variable_processing_bundles where source_id=? and generation=?",
                (row, index) -> {
                    if (
                        !context.digest().equals(row.getString("digest"))
                    ) throw new IllegalArgumentException("Processing digest mismatch");
                    return decode(row.getString("bundle_json"));
                },
                context.dataSourceId(),
                context.generation()
            )
            .stream()
            .findFirst();
    }

    public String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot encode processing data", failure);
        }
    }

    private SourceProcessingConfigEvent decode(String json) {
        try {
            return mapper.readValue(json, SourceProcessingConfigEvent.class);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Invalid persisted processing bundle", failure);
        }
    }
}

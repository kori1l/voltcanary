package com.voltcanary.telemetry.variable;

import com.voltcanary.common.events.device.SourceProcessingConfigEvent;
import com.voltcanary.telemetry.variable.domain.VariableMetricToken;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Bundles of every generation and the series catalogue of the newest one. */
@Repository
@RequiredArgsConstructor
public class ProcessingBundleStore {

    public record StoredBundle(String json, String digest) {}

    private final JdbcTemplate jdbc;

    public Optional<StoredBundle> find(UUID source, long generation) {
        return jdbc
            .query(
                "select bundle_json,digest from variable_processing_bundles where source_id=? and generation=?",
                (row, index) ->
                    new StoredBundle(row.getString("bundle_json"), row.getString("digest")),
                source,
                generation
            )
            .stream()
            .findFirst();
    }

    /** Creates the lock row of a new source, then holds it until the transaction ends. */
    public void lockSource(UUID source) {
        if (
            jdbc.queryForObject(
                "select count(*) from variable_source_locks where source_id=?",
                Integer.class,
                source
            ) == 0
        ) {
            jdbc.update("insert into variable_source_locks(source_id) values(?)", source);
        }
        jdbc.queryForObject(
            "select source_id from variable_source_locks where source_id=? for update",
            UUID.class,
            source
        );
    }

    public void insert(SourceProcessingConfigEvent event, String json) {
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
            json
        );
    }

    public long latestGeneration(UUID source) {
        return jdbc.queryForObject(
            "select max(generation) from variable_processing_bundles where source_id=?",
            Long.class,
            source
        );
    }

    /** Series missing from the bundle stay in the catalogue as disabled. */
    public void replaceCatalogue(SourceProcessingConfigEvent event) {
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
}

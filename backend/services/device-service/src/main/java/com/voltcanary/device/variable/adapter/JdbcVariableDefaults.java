package com.voltcanary.device.variable.adapter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.device.DataSourceType;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.device.variable.domain.VariablePolicy;
import com.voltcanary.device.variable.port.VariableDefaultStore;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public final class JdbcVariableDefaults implements VariableDefaultStore {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final VariableBindingRows bindings;

    public Optional<DefaultBinding> find(UUID variable) {
        return jdbc
            .query(
                "select source_type,input_paths_json,device_cursor from device_variable_default_bindings where variable_id=?",
                (row, index) ->
                    new DefaultBinding(
                        DataSourceType.valueOf(row.getString(1)),
                        bindings.paths(row.getString(2)),
                        row.getString(3)
                    ),
                variable
            )
            .stream()
            .findFirst();
    }

    public void configure(
        UUID variable,
        DataSourceType sourceType,
        Map<String, String> paths,
        UUID actor
    ) {
        String payload;
        try {
            payload = mapper.writeValueAsString(paths);
        } catch (JsonProcessingException failure) {
            throw new IllegalArgumentException("Invalid default binding", failure);
        }
        jdbc.update("delete from device_variable_default_bindings where variable_id=?", variable);
        jdbc.update(
            "insert into device_variable_default_bindings(variable_id,source_type,input_paths_json,created_by) values(?,?,?,?)",
            variable,
            sourceType.name(),
            payload,
            actor
        );
    }

    public List<UUID> pendingDevices(UUID account, String type, UUID variable, String cursor) {
        return jdbc.query(
            """
            select d.id from devices d join device_types t on t.id=d.device_type_id
            where d.account_id=? and t.code=? and d.status<>?
            and not exists (select 1 from source_variable_bindings b join data_sources s
                on s.id=b.data_source_id where b.variable_id=? and s.device_id=d.id)
            and cast(d.id as varchar)>? order by cast(d.id as varchar) limit ?
            """,
            (row, index) -> row.getObject(1, UUID.class),
            account,
            type,
            DeviceStatus.DECOMMISSIONED.name(),
            variable,
            cursor,
            VariablePolicy.DEFAULT_RECONCILE_BATCH
        );
    }

    public List<UUID> activeSources(UUID device, DataSourceType sourceType) {
        return jdbc.query(
            "select id from data_sources where device_id=? and source_type=? and enabled=true and status=? order by id",
            (row, index) -> row.getObject(1, UUID.class),
            device,
            sourceType.name(),
            SourceStatus.ACTIVE.name()
        );
    }

    public void advanceCursor(UUID variable, String cursor) {
        jdbc.update(
            "update device_variable_default_bindings set device_cursor=? where variable_id=?",
            cursor,
            variable
        );
    }
}

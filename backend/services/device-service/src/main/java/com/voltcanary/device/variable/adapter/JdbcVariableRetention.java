package com.voltcanary.device.variable.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.device.domain.SourceRuntimeJson;
import com.voltcanary.device.variable.port.VariableRetentionReads;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public final class JdbcVariableRetention implements VariableRetentionReads {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final VariableBindingRows bindings;

    public Snapshot lockAndRead(UUID source) {
        jdbc.queryForList("select id from data_sources where id=? for update", source);
        var dependencies = jdbc.query(
            "select input_paths_json from source_variable_bindings where data_source_id=? and enabled=true",
            (row, index) -> bindings.paths(row.getString(1)),
            source
        );
        if (dependencies.isEmpty()) {
            return new Snapshot(List.of(), Map.of());
        }
        String mapping = jdbc.queryForObject(
            "select mapping_json from data_sources where id=?",
            String.class,
            source
        );
        return new Snapshot(dependencies, SourceRuntimeJson.objectMap(mapper, mapping));
    }
}

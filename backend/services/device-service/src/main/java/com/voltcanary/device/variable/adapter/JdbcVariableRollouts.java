package com.voltcanary.device.variable.adapter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.variable.domain.VariablePolicy;
import com.voltcanary.device.variable.domain.VariableRolloutStatus;
import com.voltcanary.device.variable.port.VariableRolloutStore;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public final class JdbcVariableRollouts implements VariableRolloutStore {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final VariableBindingRows bindings;
    private final Clock clock;

    public void insert(Intent intent, UUID actor) {
        String payload;
        try {
            payload = mapper.writeValueAsString(intent.inputPaths());
        } catch (JsonProcessingException failure) {
            throw new IllegalArgumentException("Invalid rollout inputs", failure);
        }
        jdbc.update(
            """
            insert into variable_rollout_targets
            (id,variable_id,revision,data_source_id,input_paths_json,enabled,status,created_by,updated_at,expected_binding_version)
            values(?,?,?,?,?,?,?,?,?,?)
            """,
            intent.id(),
            intent.variableId(),
            intent.revision(),
            intent.sourceId(),
            payload,
            intent.enabled(),
            intent.status().name(),
            actor,
            Timestamp.from(clock.instant()),
            intent.expectedVersion()
        );
    }

    public Intent find(UUID variable, UUID id) {
        return jdbc
            .query(
                """
                select r.*,s.device_id from variable_rollout_targets r join data_sources s on s.id=r.data_source_id
                where r.id=? and r.variable_id=?
                """,
                this::read,
                id,
                variable
            )
            .stream()
            .findFirst()
            .orElseThrow(() ->
                DeviceFailure.VARIABLE_ROLLOUT_TARGET_NOT_FOUND.because("Rollout target not found")
            );
    }

    public VariableRolloutStatus lockStatus(UUID id) {
        return VariableRolloutStatus.valueOf(
            jdbc.queryForObject(
                "select status from variable_rollout_targets where id=? for update",
                String.class,
                id
            )
        );
    }

    public void update(UUID id, VariableRolloutStatus status, String diagnostic) {
        jdbc.update(
            "update variable_rollout_targets set status=?,diagnostic=?,updated_at=? where id=?",
            status.name(),
            diagnostic,
            Timestamp.from(clock.instant()),
            id
        );
    }

    public List<Intent> list(UUID variable) {
        return jdbc.query(
            """
            select r.*,s.device_id from variable_rollout_targets r join data_sources s on s.id=r.data_source_id
            where r.variable_id=? order by r.updated_at desc,r.id limit ?
            """,
            this::read,
            variable,
            VariablePolicy.MAX_LISTED_ROLLOUTS
        );
    }

    private Intent read(ResultSet row, int index) throws SQLException {
        return new Intent(
            row.getObject("id", UUID.class),
            row.getObject("variable_id", UUID.class),
            row.getObject("device_id", UUID.class),
            row.getObject("data_source_id", UUID.class),
            row.getInt("revision"),
            row.getInt("expected_binding_version"),
            bindings.paths(row.getString("input_paths_json")),
            row.getBoolean("enabled"),
            VariableRolloutStatus.valueOf(row.getString("status")),
            row.getString("diagnostic")
        );
    }
}

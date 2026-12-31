package com.voltcanary.device.variable.adapter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.events.telemetry.VariableContract;
import com.voltcanary.common.events.telemetry.VariableOrigin;
import com.voltcanary.common.events.telemetry.VariableUnit;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.exception.NotFoundException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.variable.domain.VariableDefinition;
import com.voltcanary.device.variable.domain.VariablePolicy;
import com.voltcanary.device.variable.domain.VariableRevision;
import com.voltcanary.device.variable.domain.VariableRevisionState;
import com.voltcanary.device.variable.port.VariableStore;
import jakarta.persistence.EntityManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class JdbcVariableStore implements VariableStore {

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final ObjectMapper mapper;
    private final EntityManager entities;
    private final Clock clock;

    public void lockAccount(UUID accountId) {
        entities.flush();
        jdbc.queryForObject("select id from accounts where id=? for update", UUID.class, accountId);
    }

    public VariableDefinition get(UUID accountId, String type, UUID id) {
        return jdbc
            .query(
                "select * from device_variables where account_id=? and device_type=? and id=?",
                this::definition,
                accountId,
                type,
                id
            )
            .stream()
            .findFirst()
            .orElseThrow(() -> new NotFoundException(DeviceMessages.VARIABLE_NOT_FOUND));
    }

    public List<VariableDefinition> list(UUID accountId, String type) {
        return jdbc.query(
            "select * from device_variables where account_id=? and device_type=? order by variable_key",
            this::definition,
            accountId,
            type
        );
    }

    public void insert(VariableDefinition definition, UUID actor) {
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.update(
            """
            insert into device_variables
            (id,account_id,device_type,variable_key,label,origin,unit,version,archived,
             created_by,updated_by,created_at,updated_at)
            values(?,?,?,?,?,?,?,?,false,?,?,?,?)
            """,
            definition.id(),
            definition.accountId(),
            definition.deviceType(),
            definition.key(),
            definition.label(),
            definition.origin().name(),
            definition.unit().symbol(),
            VariablePolicy.INITIAL_DEFINITION_VERSION,
            actor,
            actor,
            now,
            now
        );
    }

    public void advance(
        UUID id,
        int expectedVersion,
        UUID actor,
        boolean archive,
        Integer defaultRevision
    ) {
        int changed = jdbc.update(
            """
            update device_variables set version=version+1,archived=?,default_revision=?,
            updated_by=?,updated_at=? where id=? and version=?
            """,
            archive,
            defaultRevision,
            actor,
            Timestamp.from(clock.instant()),
            id,
            expectedVersion
        );
        if (changed != VariablePolicy.MATCHED_ROW_COUNT) {
            throw DeviceFailure.VARIABLE_CHANGED.because("Variable changed; reload");
        }
    }

    public void insertRevision(UUID id, VariableRevision revision, UUID actor) {
        jdbc.update(
            """
            insert into device_variable_revisions
            (variable_id,revision,state,contract_json,digest,created_by,created_at) values(?,?,?,?,?,?,?)
            """,
            id,
            revision.revision(),
            revision.state().name(),
            json(revision.contract()),
            revision.digest(),
            actor,
            Timestamp.from(clock.instant())
        );
    }

    public VariableRevision revision(UUID id, int revision) {
        return jdbc
            .query(
                "select * from device_variable_revisions where variable_id=? and revision=?",
                this::revisionRow,
                id,
                revision
            )
            .stream()
            .findFirst()
            .orElseThrow(JdbcVariableStore::revisionNotFound);
    }

    public Map<RevisionKey, VariableRevision> revisions(Set<RevisionKey> keys) {
        Map<RevisionKey, VariableRevision> found = new HashMap<>();
        if (keys.isEmpty()) {
            return found;
        }
        named.query(
            "select * from device_variable_revisions where (variable_id,revision) in (:keys)",
            Map.of(
                "keys",
                keys
                    .stream()
                    .map(key -> new Object[] { key.variableId(), key.revision() })
                    .toList()
            ),
            row -> {
                found.put(
                    new RevisionKey(
                        row.getObject("variable_id", UUID.class),
                        row.getInt("revision")
                    ),
                    revisionRow(row, 0)
                );
            }
        );
        if (found.size() != keys.size()) {
            throw revisionNotFound();
        }
        return found;
    }

    private static NotFoundException revisionNotFound() {
        return new NotFoundException(DeviceMessages.VARIABLE_REVISION_NOT_FOUND);
    }

    public List<VariableRevision> revisions(UUID id) {
        return jdbc.query(
            "select * from device_variable_revisions where variable_id=? order by revision",
            this::revisionRow,
            id
        );
    }

    public void publish(UUID id, int revision, UUID actor) {
        int changed = jdbc.update(
            "update device_variable_revisions set state=?,published_by=?,published_at=? where variable_id=? and revision=? and state=?",
            VariableRevisionState.PUBLISHED.name(),
            actor,
            Timestamp.from(clock.instant()),
            id,
            revision,
            VariableRevisionState.DRAFT.name()
        );
        if (changed != VariablePolicy.MATCHED_ROW_COUNT) {
            throw DeviceFailure.VARIABLE_REVISION_PUBLISHED.because("Revision already published");
        }
    }

    public void rename(UUID id, String label) {
        jdbc.update("update device_variables set label=? where id=?", label, id);
    }

    private VariableDefinition definition(ResultSet row, int index) throws SQLException {
        return new VariableDefinition(
            row.getObject("id", UUID.class),
            row.getObject("account_id", UUID.class),
            row.getString("device_type"),
            row.getString("variable_key"),
            row.getString("label"),
            VariableOrigin.valueOf(row.getString("origin")),
            VariableUnit.fromWire(row.getString("unit")),
            row.getInt("version"),
            row.getBoolean("archived"),
            row.getObject("default_revision", Integer.class)
        );
    }

    private VariableRevision revisionRow(ResultSet row, int index) throws SQLException {
        try {
            return new VariableRevision(
                row.getInt("revision"),
                VariableRevisionState.valueOf(row.getString("state")),
                row.getString("digest"),
                mapper.readValue(row.getString("contract_json"), VariableContract.class)
            );
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Invalid stored variable contract", failure);
        }
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException failure) {
            throw new IllegalArgumentException("Invalid contract", failure);
        }
    }
}

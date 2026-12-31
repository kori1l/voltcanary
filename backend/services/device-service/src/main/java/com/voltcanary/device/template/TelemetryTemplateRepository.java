package com.voltcanary.device.template;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.events.telemetry.TelemetryFieldPolicy;
import com.voltcanary.device.template.TelemetryTemplates.Target;
import com.voltcanary.device.template.TelemetryTemplates.Template;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
class TelemetryTemplateRepository {

    private static final int VERSION_INCREMENT = 1;
    private static final int UPDATED = 1;

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    List<Template> findByOwner(UUID owner) {
        return jdbc.query(
            "select * from telemetry_field_templates where owner_id=? order by name,id",
            (row, index) ->
                new Template(
                    row.getObject("id", UUID.class),
                    row.getString("name"),
                    row.getString("device_type"),
                    row.getInt("version"),
                    decode(row.getString("policy_json"))
                ),
            owner
        );
    }

    void insert(UUID owner, Template template, Instant now) {
        jdbc.update(
            "insert into telemetry_field_templates(id,owner_id,name,device_type,version,policy_json,updated_at) values(?,?,?,?,?,?,?)",
            template.id(),
            owner,
            template.name(),
            template.deviceType(),
            template.version(),
            encode(template.policy()),
            Timestamp.from(now)
        );
    }

    /** @return whether the template still had the version that the edit is based on */
    boolean update(UUID owner, Template edited, Instant now) {
        int changed = jdbc.update(
            "update telemetry_field_templates set name=?,device_type=?,version=version+?,policy_json=?,updated_at=? where id=? and owner_id=? and version=?",
            edited.name(),
            edited.deviceType(),
            VERSION_INCREMENT,
            encode(edited.policy()),
            Timestamp.from(now),
            edited.id(),
            owner,
            edited.version()
        );
        return changed == UPDATED;
    }

    /** Sources of an active owner, narrowed to a device type or to users of one template. */
    List<Target> findTargets(UUID owner, String deviceType, UUID templateId, int rows) {
        String reference = templateId == null ? "" : templateId.toString();
        return jdbc.query(
            """
            select d.id as device_id,s.id as source_id from data_sources s
            join devices d on d.id=s.device_id join accounts a on a.id=d.account_id
            join device_types t on t.id=d.device_type_id
            where a.user_id=? and a.status=? and (?='' or t.code=?) and (?='' or s.mapping_json like ?)
            order by d.id,s.id limit ?
            """,
            (row, index) ->
                new Target(
                    row.getObject("device_id", UUID.class),
                    row.getObject("source_id", UUID.class)
                ),
            owner,
            AccountStatus.ACTIVE.name(),
            deviceType == null ? "" : deviceType,
            deviceType == null ? "" : deviceType,
            reference,
            "%" + reference + "%",
            rows
        );
    }

    private String encode(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException failure) {
            throw new IllegalArgumentException("Invalid policy", failure);
        }
    }

    private TelemetryFieldPolicy decode(String json) {
        try {
            return mapper.readValue(json, TelemetryFieldPolicy.class);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Invalid stored policy", failure);
        }
    }
}

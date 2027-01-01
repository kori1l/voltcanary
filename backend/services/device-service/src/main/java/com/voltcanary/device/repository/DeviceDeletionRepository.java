package com.voltcanary.device.repository;

import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.device.domain.DeviceDeletionParticipant;
import com.voltcanary.device.domain.DeviceDeletionReceipt;
import com.voltcanary.device.domain.DeviceDeletionStatus;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class DeviceDeletionRepository {

    private static final String HSL_SOURCE_PREFIX = "hsl-";

    /** A deletion whose participants have not all confirmed their cleanup. */
    public record Unfinished(
        UUID device,
        Set<DeviceDeletionParticipant> completed,
        boolean usesHsl
    ) {}

    public record NewDeletion(
        UUID device,
        UUID account,
        UUID user,
        String name,
        String deviceType,
        boolean deleteHistory,
        String sourceIdsJson
    ) {}

    private final JdbcTemplate jdbc;

    public void insert(NewDeletion deletion, Instant createdAt) {
        jdbc.update(
            "insert into device_deletions(device_id,account_id,user_id,name,device_type,delete_history,source_ids_json,status,completed_steps,created_at,updated_at) " +
                "values (?,?,?,?,?,?,?,?,'',?,?)",
            deletion.device(),
            deletion.account(),
            deletion.user(),
            deletion.name(),
            deletion.deviceType(),
            deletion.deleteHistory(),
            deletion.sourceIdsJson(),
            DeviceDeletionStatus.PENDING.name(),
            Timestamp.from(createdAt),
            Timestamp.from(createdAt)
        );
    }

    public List<DeviceDeletionReceipt> findByAccount(UUID account) {
        return jdbc.query(
            "select * from device_deletions where account_id=? order by created_at desc",
            (row, index) ->
                new DeviceDeletionReceipt(
                    row.getObject("device_id", UUID.class),
                    row.getString("name"),
                    row.getString("device_type"),
                    row.getBoolean("delete_history"),
                    DeviceDeletionStatus.valueOf(row.getString("status")),
                    row.getString("completed_steps"),
                    row.getString("last_error"),
                    row.getTimestamp("created_at").toInstant()
                ),
            account
        );
    }

    public boolean historyRetainedFor(UUID device, UUID user) {
        return Boolean.TRUE.equals(
            jdbc.queryForObject(
                "select count(*) > 0 from device_deletions deletion join accounts account on account.id=deletion.account_id " +
                    "where deletion.device_id=? and account.user_id=? and account.status=? and deletion.delete_history=false",
                Boolean.class,
                device,
                user,
                AccountStatus.ACTIVE.name()
            )
        );
    }

    /** Whether the history goes too; empty for a device without a deletion. */
    public Optional<Boolean> deletesHistory(UUID device) {
        return jdbc
            .queryForList(
                "select delete_history from device_deletions where device_id=?",
                Boolean.class,
                device
            )
            .stream()
            .findFirst();
    }

    public List<UUID> sourcesOf(UUID device) {
        return jdbc.queryForList(
            "select id from data_sources where device_id=?",
            UUID.class,
            device
        );
    }

    public boolean temporaryDemo(UUID device, UUID account) {
        return Boolean.TRUE.equals(
            jdbc.queryForObject(
                "select exists(select 1 from usage_device where device_id=? and account_id=? and temporary_demo)",
                Boolean.class,
                device,
                account
            )
        );
    }

    public List<Unfinished> oldestUnfinished(int limit) {
        return jdbc.query(
            "select device_id,completed_steps,source_ids_json from device_deletions where status <> ? order by updated_at limit ?",
            (row, index) ->
                new Unfinished(
                    row.getObject("device_id", UUID.class),
                    DeviceDeletionParticipant.parse(row.getString("completed_steps")),
                    String.valueOf(row.getString("source_ids_json")).contains(HSL_SOURCE_PREFIX)
                ),
            DeviceDeletionStatus.COMPLETED.name(),
            limit
        );
    }

    public void saveCompletedSteps(UUID device, Set<DeviceDeletionParticipant> completed) {
        jdbc.update(
            "update device_deletions set completed_steps=?,updated_at=CURRENT_TIMESTAMP where device_id=?",
            DeviceDeletionParticipant.format(completed),
            device
        );
    }

    /** The new update time moves the deletion behind the others, so it cannot block them. */
    public void postpone(UUID device, String error) {
        jdbc.update(
            "update device_deletions set status=?,last_error=?,updated_at=CURRENT_TIMESTAMP where device_id=?",
            DeviceDeletionStatus.PENDING.name(),
            error,
            device
        );
    }

    /** @return whether the history goes too */
    public boolean lockForCompletion(UUID device) {
        return Boolean.TRUE.equals(
            jdbc.queryForObject(
                "select delete_history from device_deletions where device_id=? for update",
                Boolean.class,
                device
            )
        );
    }

    public void complete(UUID device) {
        jdbc.update(
            "update device_deletions set status=?,last_error=null,updated_at=CURRENT_TIMESTAMP where device_id=?",
            DeviceDeletionStatus.COMPLETED.name(),
            device
        );
    }

    /** Removes the device with everything the registry keeps about it. */
    public void purgeRegistry(UUID device) {
        for (String table : List.of("source_variable_bindings", "variable_rollout_targets")) {
            jdbc.update(
                "delete from " +
                    table +
                    " where data_source_id in (select id from data_sources where device_id=?)",
                device
            );
        }
        // Mapping receipts point at binding snapshots by value, so both are erased together.
        // Snapshots also block the device row: their device key does not cascade.
        for (String table : List.of(
            "cfg_source_mapping_receipt",
            "cfg_source_binding_snapshot",
            "source_processing_bundles",
            "operating_schedule_revisions",
            "operational_fact_revisions"
        )) {
            jdbc.update("delete from " + table + " where device_id=?", device);
        }
        jdbc.update("delete from devices where id=? and deleted_at is not null", device);
    }
}

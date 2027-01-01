package com.voltcanary.device.commercial;

import com.voltcanary.common.events.device.DataSourceType;
import com.voltcanary.common.web.Commercial.DemoState;
import com.voltcanary.common.web.Commercial.Plan;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Devices that the usage ledger admitted, among them the temporary demonstrations. */
@Repository
@RequiredArgsConstructor
class DemoDeviceRepository {

    /** Demonstration that a trial revision admitted. */
    record TrialDemo(UUID account, UUID device, UUID revision) {}

    record ExpiredDemo(UUID account, UUID device) {}

    private final JdbcTemplate jdbc;

    /** @param expiry end of a temporary demonstration, or null */
    void insert(DeviceAdmission.Batch batch, UUID device, Instant expiry) {
        jdbc.update(
            """
            insert into usage_device(device_id,account_id,operation_id,temporary_demo,demo_expires_at)
            values(?,?,?,?,?)
            """,
            device,
            batch.account(),
            batch.operation(),
            batch.demo(),
            expiry == null ? null : Timestamp.from(expiry)
        );
    }

    DemoState state(UUID account, UUID device) {
        return jdbc
            .query(
                "select demo_expires_at from usage_device where account_id=? and device_id=? and temporary_demo",
                (row, index) -> {
                    var expiry = row.getTimestamp(1);
                    return new DemoState(true, expiry == null ? null : expiry.toInstant());
                },
                account,
                device
            )
            .stream()
            .findFirst()
            .orElse(DemoState.PERMANENT);
    }

    List<ExpiredDemo> expired(Instant now) {
        return jdbc.query(
            """
            select u.account_id,u.device_id from usage_device u
            join devices d on d.id=u.device_id and d.account_id=u.account_id
            where u.temporary_demo and u.demo_expires_at<=? and d.deleted_at is null
            order by d.id
            """,
            (row, index) ->
                new ExpiredDemo(row.getObject(1, UUID.class), row.getObject(2, UUID.class)),
            Timestamp.from(now)
        );
    }

    /** Demonstrations of a running trial that only a simulator feeds. */
    List<TrialDemo> simulatedDuringTrial(Instant now) {
        return jdbc.query(
            """
            select u.account_id,u.device_id,o.revision_id from usage_device u
            join devices d on d.id=u.device_id and d.account_id=u.account_id
            join usage_operation o on o.account_id=u.account_id and o.operation_id=u.operation_id
            join usage_revision r on r.id=o.revision_id
            where u.temporary_demo and d.deleted_at is null and r.ends_at>? and r.plan_kind=?
            and not exists(select 1 from data_sources s where s.device_id=d.id and s.source_type<>?)
            """,
            (row, index) -> trialDemo(row),
            Timestamp.from(now),
            Plan.TRIAL.name(),
            DataSourceType.SIMULATOR.name()
        );
    }

    List<TrialDemo> afterTrial(Instant now) {
        return jdbc.query(
            """
            select u.account_id,u.device_id,o.revision_id from usage_device u
            join devices d on d.id=u.device_id and d.account_id=u.account_id
            join usage_operation o on o.account_id=u.account_id and o.operation_id=u.operation_id
            join usage_revision r on r.id=o.revision_id
            where u.temporary_demo and d.deleted_at is null and r.ends_at<=? and r.plan_kind=?
            order by d.id
            """,
            (row, index) -> trialDemo(row),
            Timestamp.from(now),
            Plan.TRIAL.name()
        );
    }

    private static TrialDemo trialDemo(ResultSet row) throws SQLException {
        return new TrialDemo(
            row.getObject(1, UUID.class),
            row.getObject(2, UUID.class),
            row.getObject(3, UUID.class)
        );
    }
}

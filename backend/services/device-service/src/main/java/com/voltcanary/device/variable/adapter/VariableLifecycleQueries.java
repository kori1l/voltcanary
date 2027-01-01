package com.voltcanary.device.variable.adapter;

import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.device.variable.domain.VariableRolloutStatus;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Finds the unfinished variable work of active accounts. */
@Repository
@RequiredArgsConstructor
class VariableLifecycleQueries {

    record Pending(UUID target, UUID variable, String deviceType, UUID owner) {}

    record Inherited(UUID variable, String deviceType, UUID owner) {}

    private final JdbcTemplate jdbc;

    List<Pending> pendingRollouts(int rows) {
        return jdbc.query(
            """
            select r.id,r.variable_id,v.device_type,a.user_id from variable_rollout_targets r
            join device_variables v on v.id=r.variable_id join accounts a on a.id=v.account_id
            where r.status=? and a.status=? order by r.updated_at,r.id limit ?
            """,
            (row, index) ->
                new Pending(
                    row.getObject("id", UUID.class),
                    row.getObject("variable_id", UUID.class),
                    row.getString("device_type"),
                    row.getObject("user_id", UUID.class)
                ),
            VariableRolloutStatus.PENDING.name(),
            AccountStatus.ACTIVE.name(),
            rows
        );
    }

    List<Inherited> defaultsAfter(String cursor, int rows) {
        return jdbc.query(
            """
            select v.id,v.device_type,a.user_id from device_variables v
            join device_variable_default_bindings b on b.variable_id=v.id
            join accounts a on a.id=v.account_id
            where v.archived=false and a.status=? and cast(v.id as varchar)>?
            order by cast(v.id as varchar) limit ?
            """,
            (row, index) ->
                new Inherited(
                    row.getObject("id", UUID.class),
                    row.getString("device_type"),
                    row.getObject("user_id", UUID.class)
                ),
            AccountStatus.ACTIVE.name(),
            cursor,
            rows
        );
    }
}

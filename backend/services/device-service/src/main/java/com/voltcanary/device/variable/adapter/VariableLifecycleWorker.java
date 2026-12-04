package com.voltcanary.device.variable.adapter;

import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.security.DeviceActorRole;
import com.voltcanary.device.variable.application.VariableDefaults;
import com.voltcanary.device.variable.application.VariableRollouts;
import com.voltcanary.device.variable.domain.VariableRolloutStatus;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class VariableLifecycleWorker {

    private static final long RECONCILE_INTERVAL_MS = 15_000;
    private static final int SCAN_BATCH_ROWS = 50;
    private final JdbcTemplate jdbc;
    private final VariableRollouts rollouts;
    private final VariableDefaults defaults;
    private String defaultCursor = "";

    @Scheduled(fixedDelay = RECONCILE_INTERVAL_MS, initialDelay = RECONCILE_INTERVAL_MS)
    public void runOnce() {
        jdbc.query(
            """
            select r.id,r.variable_id,v.device_type,a.user_id from variable_rollout_targets r
            join device_variables v on v.id=r.variable_id join accounts a on a.id=v.account_id
            where r.status=? and a.status=? order by r.updated_at,r.id limit ?
            """,
            (row, index) -> {
                UUID id = row.getObject("id", UUID.class);
                try {
                    rollouts.resume(
                        actor(row.getObject("user_id", UUID.class)),
                        row.getString("device_type"),
                        row.getObject("variable_id", UUID.class),
                        id
                    );
                } catch (RuntimeException failure) {
                    log.warn(
                        "Variable rollout temporarily unavailable targetId={} cause={}",
                        id,
                        failure.getClass().getSimpleName()
                    );
                }
                return id;
            },
            VariableRolloutStatus.PENDING.name(),
            AccountStatus.ACTIVE.name(),
            SCAN_BATCH_ROWS
        );
        var scannedDefaults = jdbc.query(
            """
            select v.id,v.device_type,a.user_id from device_variables v
            join device_variable_default_bindings b on b.variable_id=v.id
            join accounts a on a.id=v.account_id
            where v.archived=false and a.status=? and cast(v.id as varchar)>?
            order by cast(v.id as varchar) limit ?
            """,
            (row, index) -> {
                UUID id = row.getObject("id", UUID.class);
                defaultCursor = id.toString();
                try {
                    defaults.reconcile(
                        actor(row.getObject("user_id", UUID.class)),
                        row.getString("device_type"),
                        id
                    );
                } catch (RuntimeException failure) {
                    log.warn(
                        "Variable inheritance temporarily unavailable variableId={} cause={}",
                        id,
                        failure.getClass().getSimpleName()
                    );
                }
                return id;
            },
            AccountStatus.ACTIVE.name(),
            defaultCursor,
            SCAN_BATCH_ROWS
        );
        if (scannedDefaults.isEmpty()) defaultCursor = "";
    }

    private AuthenticatedUser actor(UUID id) {
        return new AuthenticatedUser(id, null, DeviceActorRole.USER);
    }
}

package com.voltcanary.device.variable.adapter;

import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.security.DeviceActorRole;
import com.voltcanary.device.variable.adapter.VariableLifecycleQueries.Inherited;
import com.voltcanary.device.variable.adapter.VariableLifecycleQueries.Pending;
import com.voltcanary.device.variable.application.VariableDefaults;
import com.voltcanary.device.variable.application.VariableRollouts;
import com.voltcanary.device.variable.domain.VariablePolicy;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class VariableLifecycleWorker {

    private static final long RECONCILE_INTERVAL_MS = 15_000;
    private static final int SCAN_BATCH_ROWS = 50;

    private final VariableLifecycleQueries queries;
    private final VariableRollouts rollouts;
    private final VariableDefaults defaults;
    private String defaultCursor = VariablePolicy.BEFORE_FIRST_DEVICE_CURSOR;

    @Scheduled(fixedDelay = RECONCILE_INTERVAL_MS, initialDelay = RECONCILE_INTERVAL_MS)
    public void runOnce() {
        for (Pending rollout : queries.pendingRollouts(SCAN_BATCH_ROWS)) {
            resume(rollout);
        }
        var inherited = queries.defaultsAfter(defaultCursor, SCAN_BATCH_ROWS);
        for (Inherited variable : inherited) {
            defaultCursor = variable.variable().toString();
            reconcile(variable);
        }
        if (inherited.isEmpty()) {
            defaultCursor = VariablePolicy.BEFORE_FIRST_DEVICE_CURSOR;
        }
    }

    private void resume(Pending rollout) {
        try {
            rollouts.resume(
                actor(rollout.owner()),
                rollout.deviceType(),
                rollout.variable(),
                rollout.target()
            );
        } catch (RuntimeException failure) {
            log.warn(
                "Variable rollout temporarily unavailable targetId={} cause={}",
                rollout.target(),
                failure.getClass().getSimpleName()
            );
        }
    }

    private void reconcile(Inherited variable) {
        try {
            defaults.reconcile(actor(variable.owner()), variable.deviceType(), variable.variable());
        } catch (RuntimeException failure) {
            log.warn(
                "Variable inheritance temporarily unavailable variableId={} cause={}",
                variable.variable(),
                failure.getClass().getSimpleName()
            );
        }
    }

    private AuthenticatedUser actor(UUID id) {
        return new AuthenticatedUser(id, null, DeviceActorRole.USER);
    }
}

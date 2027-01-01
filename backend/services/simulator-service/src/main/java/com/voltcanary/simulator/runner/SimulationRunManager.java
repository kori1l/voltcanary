package com.voltcanary.simulator.runner;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.simulator.domain.SimulationConfig;
import com.voltcanary.simulator.domain.SimulationFailure;
import com.voltcanary.simulator.domain.SimulationRun;
import com.voltcanary.simulator.domain.SimulationRunStatus;
import com.voltcanary.simulator.dto.SimulationRunResponse;
import com.voltcanary.simulator.repository.SimulationConfigRepository;
import com.voltcanary.simulator.repository.SimulationRunRepository;
import com.voltcanary.simulator.runner.SimulationStartChecks.Startable;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Starts and stops simulation runs on request of a user. */
@Service
@RequiredArgsConstructor
public class SimulationRunManager {

    private final SimulationStartChecks checks;
    private final SimulationRunReconciliation reconciliation;
    private final SimulatorUsage usage;
    private final TransactionTemplate simulationTransactions;
    private final SimulationRunLifecycle lifecycle;
    private final SimulationTicks ticks;
    private final SimulationConfigRepository configs;
    private final SimulationRunRepository runs;

    /**
     * The calls to other services happen without an open transaction. The slot is taken before the
     * run is written, because another service cannot roll back with this database.
     */
    public SimulationRunResponse start(UUID userId, UUID deviceId) {
        Startable startable = checks.startable(userId, deviceId);
        reconciliation.stopRunsWithExpiredLease();
        checks.requireNoActiveRun(deviceId);
        UUID accountId = checks.account(deviceId);
        UUID runId = UUID.randomUUID();
        usage.require(accountId, runId);
        boolean started = false;
        try {
            SimulationRunResponse response = simulationTransactions.execute(status ->
                startWithSlot(runId, accountId, userId, startable)
            );
            started = true;
            return response;
        } finally {
            if (!started) {
                usage.release(accountId, runId);
            }
        }
    }

    private SimulationRunResponse startWithSlot(
        UUID runId,
        UUID accountId,
        UUID userId,
        Startable startable
    ) {
        SimulationConfig config = startable.config();
        // The device can be deleted and another replica can start while the slot is taken.
        checks.requireWritable(config.getDeviceId());
        checks.requireNoActiveRun(config.getDeviceId());
        SimulationRun run = lifecycle.open(runId, accountId, userId, config, startable.model());
        ticks.scheduleAfterCommit(run, config.getSourceToken(), startable.model());
        return SimulationRunResponse.of(run, config);
    }

    @Transactional
    public SimulationRunResponse stop(UUID deviceId, String reason) {
        SimulationConfig config = configs.required(deviceId);
        SimulationRun run = runs
            .findFirstByDeviceIdAndStatusOrderByStartedAtDesc(deviceId, SimulationRunStatus.RUNNING)
            .orElseThrow(() ->
                new ApplicationFailure(
                    SimulationFailure.RUNNING_SIMULATION_NOT_FOUND,
                    "Running simulation not found"
                )
            );
        lifecycle.requestStop(run, reason);
        return SimulationRunResponse.of(run, config);
    }
}

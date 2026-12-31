package com.voltcanary.simulator.runner;

import com.voltcanary.simulator.domain.SimulationRun;
import com.voltcanary.simulator.domain.SimulationRunStatus;
import com.voltcanary.simulator.repository.DeviceHistoryRepository;
import com.voltcanary.simulator.repository.SimulationRunRepository;
import com.voltcanary.simulator.yaml.SimulationConfigModel;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Short transactions around a running simulation. Calls to other services happen between them, so
 * every write checks again that the run is still active and still belongs to this replica.
 */
@Component
@RequiredArgsConstructor
class ActiveSimulationRuns {

    private final TransactionTemplate simulationTransactions;
    private final SimulationRunRepository runs;
    private final DeviceHistoryRepository history;
    private final RunningSimulationRegistry registry;
    private final SimulatorLease lease;
    private final SimulationRunLifecycle lifecycle;

    /** Returns the run if this replica may execute it now. Otherwise it ends the local work. */
    Optional<SimulationRun> forTick(UUID runId) {
        return simulationTransactions.execute(status -> {
            SimulationRun run = runs.findById(runId).orElseThrow();
            boolean owned = history.writable(run.getDeviceId()) && lease.heldFor(run);
            if (owned && run.getStatus() == SimulationRunStatus.RUNNING) {
                return Optional.of(run);
            }
            registry.cancel(run.getDeviceId());
            if (owned && run.getStatus() == SimulationRunStatus.STOPPING) {
                lifecycle.completeStop(run);
            }
            return Optional.empty();
        });
    }

    /** Returns false when the run was stopped or taken over after {@link #forTick}. */
    boolean extendLease(UUID runId, SimulationConfigModel model) {
        return runs.extendLease(runId, lease.owner(), lease.until(model)) > 0;
    }

    /** Returns false when the run ended while the point was being sent. */
    boolean recordPoint(UUID runId, long generatedPoints, SimulationConfigModel model) {
        return runs.recordPoint(runId, lease.owner(), generatedPoints, lease.until(model)) > 0;
    }

    boolean stopOwned(UUID runId, String reason) {
        return stopIf(runId, lease::heldFor, reason);
    }

    boolean stopIf(UUID runId, Predicate<SimulationRun> condition, String reason) {
        return changeActive(runId, condition, run -> {
            registry.cancel(run.getDeviceId());
            lifecycle.stop(run, reason);
        });
    }

    boolean failOwned(UUID runId, String error) {
        return changeActive(runId, lease::heldFor, run -> {
            registry.cancel(run.getDeviceId());
            lifecycle.fail(run, error);
        });
    }

    /** The registered work of the device belongs to another run, so it is left alone. */
    void failUnscheduled(UUID runId, String error) {
        changeActive(runId, lease::heldFor, run -> lifecycle.fail(run, error));
    }

    private boolean changeActive(
        UUID runId,
        Predicate<SimulationRun> condition,
        Consumer<SimulationRun> change
    ) {
        return Boolean.TRUE.equals(
            simulationTransactions.execute(status -> {
                Optional<SimulationRun> active = runs
                    .findById(runId)
                    .filter(run -> SimulationRunStatus.ACTIVE.contains(run.getStatus()))
                    .filter(condition)
                    .filter(run -> history.writable(run.getDeviceId()));
                active.ifPresent(change);
                return active.isPresent();
            })
        );
    }
}

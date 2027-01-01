package com.voltcanary.simulator.runner;

import com.voltcanary.simulator.domain.SimulationRun;
import com.voltcanary.simulator.domain.SimulationRunStatus;
import com.voltcanary.simulator.repository.SimulationRunRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Ends the runs that lost their usage slot or the replica that executed them. */
@Component
@RequiredArgsConstructor
public class SimulationRunReconciliation {

    private final SimulationRunRepository runs;
    private final RunningSimulationRegistry registry;
    private final SimulatorLease lease;
    private final SimulatorUsage usage;
    private final ActiveSimulationRuns active;
    private final Clock clock;

    @EventListener(ApplicationReadyEvent.class)
    public void reconcileInterruptedRuns() {
        stopRunsWithExpiredLease();
    }

    @Scheduled(fixedDelayString = "${app.simulator.run-reconciliation-interval-ms:60000}")
    public void reconcileExpiredLeases() {
        stopRunsWithoutUsage();
        stopRunsWithExpiredLease();
    }

    void stopRunsWithExpiredLease() {
        Instant now = clock.instant();
        runs.findByStatusIn(SimulationRunStatus.ACTIVE)
            .stream()
            .filter(run -> expired(run, now))
            .forEach(run ->
                active.stopIf(
                    run.getId(),
                    current -> expired(current, now),
                    "Stopped because the simulator run lease expired before the run was resumed."
                )
            );
    }

    /** Usage is asked for without a transaction. Only a run that must stop is written. */
    private void stopRunsWithoutUsage() {
        List<SimulationRun> ownRuns = runs
            .findByStatusIn(SimulationRunStatus.ACTIVE)
            .stream()
            .filter(run -> registry.isRunning(run.getDeviceId()) && lease.heldFor(run))
            .toList();
        usage.refusals(ownRuns).forEach((runId, reason) -> active.stopOwned(runId, reason.name()));
    }

    private boolean expired(SimulationRun run, Instant now) {
        return (
            !registry.isRunning(run.getDeviceId()) &&
            (run.getLeaseUntil() == null || !run.getLeaseUntil().isAfter(now))
        );
    }
}

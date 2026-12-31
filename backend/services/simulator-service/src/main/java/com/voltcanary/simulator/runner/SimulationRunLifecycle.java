package com.voltcanary.simulator.runner;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.simulator.domain.SimulationConfig;
import com.voltcanary.simulator.domain.SimulationFailure;
import com.voltcanary.simulator.domain.SimulationRun;
import com.voltcanary.simulator.domain.SimulationRunEvent;
import com.voltcanary.simulator.domain.SimulationRunStatus;
import com.voltcanary.simulator.generator.SimulationGeneratorSelection;
import com.voltcanary.simulator.repository.SimulationRunEventRepository;
import com.voltcanary.simulator.repository.SimulationRunRepository;
import com.voltcanary.simulator.yaml.SimulationConfigModel;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Writes the states of a run with their events. Every method needs the transaction of the caller. */
@Component
class SimulationRunLifecycle {

    private static final String STOPPED_BY_USER = "Stopped by user";

    private final SimulationRunRepository runs;
    private final SimulationRunEventRepository events;
    private final RunningSimulationRegistry registry;
    private final SimulationGeneratorSelection generator;
    private final SimulatorUsage usage;
    private final SimulatorLease lease;
    private final MeterRegistry meters;
    private final Clock clock;

    SimulationRunLifecycle(
        SimulationRunRepository runs,
        SimulationRunEventRepository events,
        RunningSimulationRegistry registry,
        SimulationGeneratorSelection generator,
        SimulatorUsage usage,
        SimulatorLease lease,
        MeterRegistry meters,
        Clock clock
    ) {
        this.runs = runs;
        this.events = events;
        this.registry = registry;
        this.generator = generator;
        this.usage = usage;
        this.lease = lease;
        this.meters = meters;
        this.clock = clock;
        meters.gauge("simulator_active_runs", registry, RunningSimulationRegistry::activeCount);
    }

    SimulationRun open(
        UUID runId,
        UUID accountId,
        UUID userId,
        SimulationConfig config,
        SimulationConfigModel model
    ) {
        SimulationRun run = new SimulationRun();
        run.setId(runId);
        run.setConfigId(config.getId());
        run.setAccountId(accountId);
        run.setDeviceId(config.getDeviceId());
        run.setDataSourceId(config.getDataSourceId());
        run.setStatus(SimulationRunStatus.STARTING);
        run.setStartedAt(clock.instant());
        run.setStartedBy(userId);
        run.setGeneratedPoints(0);
        run.setActiveKey(SimulationRun.ACTIVE_KEY);
        run.setLeaseOwner(lease.owner());
        run.setLeaseUntil(lease.until(model));
        try {
            runs.saveAndFlush(run);
        } catch (DataIntegrityViolationException exception) {
            throw new ApplicationFailure(
                SimulationFailure.ALREADY_RUNNING,
                "Simulation is already running",
                exception
            );
        }
        event(run.getId(), SimulationRunStatus.STARTING, "Simulation starting");
        meters.counter("simulator_runs_started_total").increment();

        run.setStatus(SimulationRunStatus.RUNNING);
        runs.saveAndFlush(run);
        event(run.getId(), SimulationRunStatus.RUNNING, "Simulation running");
        return run;
    }

    /** The run ends now when this replica executes it, otherwise with the next tick of its owner. */
    void requestStop(SimulationRun run, String reason) {
        run.setStatus(SimulationRunStatus.STOPPING);
        run.setStopReason(reason == null ? STOPPED_BY_USER : reason);
        runs.save(run);
        event(run.getId(), SimulationRunStatus.STOPPING, "Simulation stopping");
        if (registry.cancel(run.getDeviceId())) {
            completeStop(run);
        }
    }

    void completeStop(SimulationRun run) {
        stop(run, run.getStopReason() == null ? STOPPED_BY_USER : run.getStopReason());
        meters.counter("simulator_runs_stopped_total").increment();
    }

    void stop(SimulationRun run, String reason) {
        run.setStopReason(reason);
        close(run, SimulationRunStatus.STOPPED, reason);
    }

    void fail(SimulationRun run, String error) {
        run.setLastError(error);
        close(run, SimulationRunStatus.FAILED, error);
        meters.counter("simulator_runs_failed_total").increment();
    }

    private void close(SimulationRun run, SimulationRunStatus status, String message) {
        generator.release(run.getId());
        run.setStatus(status);
        run.setStoppedAt(clock.instant());
        run.setActiveKey(null);
        run.setLeaseOwner(null);
        run.setLeaseUntil(null);
        runs.saveAndFlush(run);
        event(run.getId(), status, message);
        releaseSlotAfterCommit(run.getAccountId(), run.getId());
    }

    /** The slot is held until the end of the run is durable, and no lock waits for the answer. */
    private void releaseSlotAfterCommit(UUID accountId, UUID runId) {
        TransactionSynchronizationManager.registerSynchronization(
            new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    usage.release(accountId, runId);
                }
            }
        );
    }

    private void event(UUID runId, SimulationRunStatus type, String message) {
        SimulationRunEvent event = new SimulationRunEvent();
        event.setId(UUID.randomUUID());
        event.setRunId(runId);
        event.setEventType(type);
        event.setMessage(message);
        event.setCreatedAt(clock.instant());
        events.save(event);
    }
}

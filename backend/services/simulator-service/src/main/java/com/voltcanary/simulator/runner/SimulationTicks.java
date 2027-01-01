package com.voltcanary.simulator.runner;

import com.voltcanary.common.web.UsageDenied;
import com.voltcanary.simulator.domain.SimulationProfile;
import com.voltcanary.simulator.domain.SimulationRun;
import com.voltcanary.simulator.yaml.SimulationConfigModel;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Executes a run. The usage service and the telemetry entry are called without a transaction. */
@Component
@RequiredArgsConstructor
class SimulationTicks {

    private final ActiveSimulationRuns active;
    private final SimulatorUsage usage;
    private final SimulationTelemetry telemetry;
    private final CommittedSimulationScheduling scheduling;
    private final MeterRegistry meters;
    private final Clock clock;

    /** Needs the transaction that writes the run. */
    void scheduleAfterCommit(SimulationRun run, String sourceToken, SimulationConfigModel model) {
        UUID runId = run.getId();
        scheduling.afterCommit(
            run.getDeviceId(),
            runId,
            () -> tick(runId, sourceToken, model),
            model.interval().toSeconds(),
            model.profile() == SimulationProfile.VEHICLE_GPS,
            failure -> active.failUnscheduled(runId, failure.getMessage())
        );
    }

    private void tick(UUID runId, String sourceToken, SimulationConfigModel model) {
        Timer.Sample sample = Timer.start(meters);
        try {
            active.forTick(runId).ifPresent(run -> execute(run, sourceToken, model));
        } catch (RuntimeException failure) {
            if (active.failOwned(runId, failure.getMessage())) {
                telemetry.countSendError(model.protocol());
            }
        } finally {
            sample.stop(
                meters.timer("simulator_tick_duration_seconds", "protocol", model.protocol().name())
            );
        }
    }

    private void execute(SimulationRun run, String sourceToken, SimulationConfigModel model) {
        UUID runId = run.getId();
        try {
            usage.require(run.getAccountId(), runId);
        } catch (UsageDenied denied) {
            active.stopOwned(runId, denied.decision().reason().name());
            return;
        }
        if (!active.extendLease(runId, model)) {
            return;
        }
        if (
            model.profile() == SimulationProfile.VEHICLE_GPS &&
            clock.instant().isAfter(run.getStartedAt().plus(model.duration()))
        ) {
            active.stopOwned(runId, "Configured duration completed");
            return;
        }
        long number = run.getGeneratedPoints() + 1;
        if (!telemetry.sendPoint(run, number, model, sourceToken)) {
            return;
        }
        // The end of a run forgets the generator state, but this tick can have created it again.
        if (!active.recordPoint(runId, number, model)) {
            telemetry.forget(runId);
        }
    }
}

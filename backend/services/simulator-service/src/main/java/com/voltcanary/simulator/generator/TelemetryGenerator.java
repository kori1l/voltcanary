package com.voltcanary.simulator.generator;

import java.util.Optional;
import java.util.UUID;

public interface TelemetryGenerator {
    Optional<GeneratedTelemetryPoint> next(SimulationContext context);

    /** Forgets the state kept for a run that has ended. */
    void release(UUID runId);
}

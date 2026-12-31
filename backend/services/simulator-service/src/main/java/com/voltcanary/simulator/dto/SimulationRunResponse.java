package com.voltcanary.simulator.dto;

import com.voltcanary.simulator.domain.SimulationConfig;
import com.voltcanary.simulator.domain.SimulationProtocol;
import com.voltcanary.simulator.domain.SimulationRun;
import com.voltcanary.simulator.domain.SimulationRunStatus;
import java.time.Instant;
import java.util.UUID;

public record SimulationRunResponse(
    UUID runId,
    SimulationRunStatus status,
    String profile,
    SimulationProtocol protocol,
    long generatedPoints,
    Instant startedAt,
    Instant stoppedAt,
    String lastError
) {
    public static SimulationRunResponse of(SimulationRun run, SimulationConfig config) {
        return new SimulationRunResponse(
            run.getId(),
            run.getStatus(),
            config.getProfile().name(),
            config.getProtocol(),
            run.getGeneratedPoints(),
            run.getStartedAt(),
            run.getStoppedAt(),
            run.getLastError()
        );
    }
}

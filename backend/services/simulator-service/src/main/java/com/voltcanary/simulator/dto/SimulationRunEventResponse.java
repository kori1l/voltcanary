package com.voltcanary.simulator.dto;

import com.voltcanary.simulator.domain.SimulationRunStatus;
import java.time.Instant;
import java.util.UUID;

public record SimulationRunEventResponse(
    UUID id,
    SimulationRunStatus eventType,
    String message,
    Instant createdAt
) {}

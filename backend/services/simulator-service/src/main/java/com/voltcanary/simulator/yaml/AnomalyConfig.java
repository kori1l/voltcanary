package com.voltcanary.simulator.yaml;

import com.voltcanary.simulator.domain.SimulationAnomalyType;
import java.time.Duration;

public record AnomalyConfig(
    SimulationAnomalyType type,
    boolean enabled,
    Duration startAfter,
    Duration duration,
    Double powerW,
    Double growthPercent,
    Duration rampDuration
) {}

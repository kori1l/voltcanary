package com.voltcanary.simulator.domain;

import java.util.List;

public enum SimulationRunStatus {
    STARTING,
    RUNNING,
    STOPPING,
    STOPPED,
    FAILED;

    /** A device can have only one run in these states. */
    public static final List<SimulationRunStatus> ACTIVE = List.of(STARTING, RUNNING, STOPPING);
}

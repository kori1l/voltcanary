package com.voltcanary.telemetry.service;

import com.voltcanary.telemetry.variable.domain.VariableSeriesData.Descriptor;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Confirms with the device owner which variable sources belong to a device and are enabled. */
public interface VariableSources {
    record ActiveVariable(UUID dataSourceId, UUID variableId) {}

    /** Device authorization must precede this association check. */
    void require(UUID device, UUID source);

    Set<ActiveVariable> active(UUID device, List<Descriptor> descriptors);
}

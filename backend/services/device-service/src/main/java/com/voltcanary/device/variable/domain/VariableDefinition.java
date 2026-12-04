package com.voltcanary.device.variable.domain;

import com.voltcanary.common.events.telemetry.VariableOrigin;
import com.voltcanary.common.events.telemetry.VariableUnit;
import java.util.UUID;

public record VariableDefinition(
    UUID id,
    UUID accountId,
    String deviceType,
    String key,
    String label,
    VariableOrigin origin,
    VariableUnit unit,
    int version,
    boolean archived,
    Integer defaultRevision
) {}

package com.voltcanary.device.dto;

import com.voltcanary.common.business.EnergyMeterDefinition.CounterEvent;
import com.voltcanary.common.business.EnergyMeterDefinition.Method;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record EnergyMeterRequest(
    long expectedRevision,
    UUID physicalMeterId,
    UUID parentPhysicalMeterId,
    String sourceId,
    Method authoritativeMethod,
    long maxGapSeconds,
    Instant effectiveFrom,
    List<CounterEvent> counterEvents
) {}

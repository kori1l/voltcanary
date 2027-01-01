package com.voltcanary.telemetry.dto;

import com.voltcanary.telemetry.domain.SourceReading;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Latest live readings stored for one exact source revision. An empty list proves nothing arrived. */
public record SourceEvidence(
    UUID deviceId,
    UUID dataSourceId,
    String configVersion,
    Instant evaluatedAt,
    List<SourceReading> readings
) {}

package com.voltcanary.telemetry.dto;

import com.voltcanary.telemetry.domain.DisplayAggregation;
import com.voltcanary.telemetry.domain.TelemetryEnvelope;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record TelemetryEnvelopeResponse(
    UUID deviceId,
    String metric,
    List<TelemetryChartPointResponse> points,
    long rawPointCount,
    DisplayAggregation aggregationMode,
    List<TelemetryEnvelope.Bucket> buckets,
    TelemetryEnvelope.Summary summary,
    Map<String, Long> qualityCounts
) {}

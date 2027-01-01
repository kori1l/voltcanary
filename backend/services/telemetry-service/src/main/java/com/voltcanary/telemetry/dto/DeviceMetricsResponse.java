package com.voltcanary.telemetry.dto;

import java.util.List;
import java.util.UUID;

public record DeviceMetricsResponse(UUID deviceId, List<TelemetryMetricResponse> metrics) {}

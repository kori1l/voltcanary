package com.voltcanary.telemetry.domain;

import java.util.UUID;

/** The stored values of one metric of one device. */
public record MetricSeries(UUID deviceId, String metric) {}

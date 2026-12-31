package com.voltcanary.analytics.telemetry;

import java.util.UUID;

/** One metric of one device. */
public record TelemetrySeries(UUID deviceId, String metric) {}

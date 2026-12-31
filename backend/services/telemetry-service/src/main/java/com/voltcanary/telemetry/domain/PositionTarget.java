package com.voltcanary.telemetry.domain;

import java.util.UUID;

/** One position stream: a device and the external identifier of its source. */
public record PositionTarget(UUID deviceId, String sourceId) {}

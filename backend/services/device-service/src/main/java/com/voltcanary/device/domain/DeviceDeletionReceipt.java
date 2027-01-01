package com.voltcanary.device.domain;

import java.time.Instant;
import java.util.UUID;

/** What the owner sees about the removal of a device. */
public record DeviceDeletionReceipt(
    UUID deviceId,
    String name,
    String deviceType,
    boolean deleteHistory,
    DeviceDeletionStatus status,
    String completedSteps,
    String lastError,
    Instant createdAt
) {}

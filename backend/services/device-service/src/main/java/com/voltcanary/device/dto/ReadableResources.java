package com.voltcanary.device.dto;

import java.util.Set;
import java.util.UUID;

/** Asks which resources a user may read, and answers with those that the user may read. */
public record ReadableResources(Set<UUID> deviceIds, Set<UUID> locationIds) {
    public ReadableResources {
        deviceIds = deviceIds == null ? Set.of() : Set.copyOf(deviceIds);
        locationIds = locationIds == null ? Set.of() : Set.copyOf(locationIds);
    }
}

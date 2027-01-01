package com.voltcanary.device.service;

import com.voltcanary.device.domain.MaintenanceStatusFilter;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One page of maintenance operations; a null part is not restricted. */
public record MaintenanceOperationQuery(
    Instant from,
    Instant to,
    List<UUID> deviceIds,
    UUID locationId,
    MaintenanceStatusFilter status,
    boolean includeCancelled,
    Integer limit,
    Integer offset
) {}

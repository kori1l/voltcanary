package com.voltcanary.device.domain;

import com.voltcanary.common.business.EnergyMeterDefinition;
import com.voltcanary.common.business.dashboard.DashboardCadenceSource;
import com.voltcanary.common.business.dashboard.DashboardFreshnessPolicy;
import com.voltcanary.common.events.device.DeviceStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Devices and locations that match a selection.
 *
 * @param deniedBindingCount selected devices and locations that the account does not own
 */
public record DashboardScope(
    long evaluatedCount,
    long deniedBindingCount,
    List<ScopedDevice> devices,
    List<ScopedLocation> locations,
    Instant resolvedAt
) {
    public record ScopedDevice(
        UUID id,
        String name,
        String type,
        UUID locationId,
        DeviceStatus registrationStatus,
        Cadence cadence,
        Instant updatedAt,
        List<EnergyMeterDefinition> energyMeters
    ) {}

    public record ScopedLocation(UUID id, String name, UUID parentId, List<String> tags) {}

    /** @param seconds null when the sources do not configure an interval */
    public record Cadence(Long seconds, DashboardFreshnessPolicy policy) {
        public static final Cadence UNKNOWN = new Cadence(null, DashboardFreshnessPolicy.PERIODIC);

        public DashboardCadenceSource source() {
            return seconds == null
                ? DashboardCadenceSource.DASHBOARD_DEFAULT
                : DashboardCadenceSource.SOURCE_CONFIGURATION;
        }
    }
}

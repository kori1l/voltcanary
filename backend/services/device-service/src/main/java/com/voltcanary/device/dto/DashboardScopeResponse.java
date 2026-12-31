package com.voltcanary.device.dto;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.voltcanary.common.business.EnergyMeterDefinition;
import com.voltcanary.common.business.dashboard.DashboardCadenceSource;
import com.voltcanary.common.business.dashboard.DashboardFreshnessPolicy;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.web.DashboardCadenceSourceJsonDeserializer;
import com.voltcanary.common.web.DashboardCadenceSourceJsonSerializer;
import com.voltcanary.common.web.DashboardFreshnessPolicyJsonDeserializer;
import com.voltcanary.device.domain.DashboardScope;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record DashboardScopeResponse(
    UUID userId,
    UUID accountId,
    long requestedCount,
    long evaluatedCount,
    long deniedBindingCount,
    List<DeviceEntry> devices,
    List<LocationEntry> locations,
    boolean deviceTagsSupported,
    Instant resolvedAt,
    UUID workspaceId,
    String authorizationFingerprint
) {
    public static DashboardScopeResponse ofOwner(
        UUID userId,
        UUID accountId,
        DashboardScope scope
    ) {
        return of(
            userId,
            accountId,
            scope.evaluatedCount() + scope.deniedBindingCount(),
            scope.deniedBindingCount(),
            scope,
            null,
            null
        );
    }

    /** A workspace member is not told how much of the selection is hidden. */
    public static DashboardScopeResponse ofMember(
        UUID userId,
        UUID accountId,
        DashboardScope scope,
        UUID workspaceId,
        String authorizationFingerprint
    ) {
        return of(
            userId,
            accountId,
            scope.evaluatedCount(),
            0,
            scope,
            workspaceId,
            authorizationFingerprint
        );
    }

    private static DashboardScopeResponse of(
        UUID userId,
        UUID accountId,
        long requestedCount,
        long deniedBindingCount,
        DashboardScope scope,
        UUID workspaceId,
        String authorizationFingerprint
    ) {
        return new DashboardScopeResponse(
            userId,
            accountId,
            requestedCount,
            scope.evaluatedCount(),
            deniedBindingCount,
            scope.devices().stream().map(DeviceEntry::of).toList(),
            scope.locations().stream().map(LocationEntry::of).toList(),
            false,
            scope.resolvedAt(),
            workspaceId,
            authorizationFingerprint
        );
    }

    public record DeviceEntry(
        UUID id,
        String name,
        String type,
        UUID locationId,
        DeviceStatus registrationStatus,
        Long cadenceSeconds,
        @JsonDeserialize(using = DashboardCadenceSourceJsonDeserializer.class)
        @JsonSerialize(using = DashboardCadenceSourceJsonSerializer.class)
        DashboardCadenceSource cadenceSource,
        @JsonDeserialize(using = DashboardFreshnessPolicyJsonDeserializer.class)
        DashboardFreshnessPolicy sourcePolicy,
        Instant updatedAt,
        List<EnergyMeterDefinition> energyMeters
    ) {
        static DeviceEntry of(DashboardScope.ScopedDevice device) {
            return new DeviceEntry(
                device.id(),
                device.name(),
                device.type(),
                device.locationId(),
                device.registrationStatus(),
                device.cadence().seconds(),
                device.cadence().source(),
                device.cadence().policy(),
                device.updatedAt(),
                device.energyMeters()
            );
        }
    }

    public record LocationEntry(UUID id, String name, UUID parentId, List<String> tags) {
        static LocationEntry of(DashboardScope.ScopedLocation location) {
            return new LocationEntry(
                location.id(),
                location.name(),
                location.parentId(),
                location.tags()
            );
        }
    }
}

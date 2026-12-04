package com.voltcanary.device.dto;

import com.voltcanary.common.business.EnergyMeterDefinition;
import com.voltcanary.common.business.dashboard.DashboardCadenceSource;
import com.voltcanary.common.business.dashboard.DashboardFreshnessPolicy;
import com.voltcanary.common.events.device.DeviceStatus;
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
    public DashboardScopeResponse(
        UUID userId,
        UUID accountId,
        long requestedCount,
        long evaluatedCount,
        long deniedBindingCount,
        List<DeviceEntry> devices,
        List<LocationEntry> locations,
        boolean deviceTagsSupported,
        Instant resolvedAt
    ) {
        this(
            userId,
            accountId,
            requestedCount,
            evaluatedCount,
            deniedBindingCount,
            devices,
            locations,
            deviceTagsSupported,
            resolvedAt,
            null,
            null
        );
    }

    public record DeviceEntry(
        UUID id,
        String name,
        String type,
        UUID locationId,
        DeviceStatus registrationStatus,
        Long cadenceSeconds,
        @com.fasterxml.jackson.databind.annotation.JsonDeserialize(
            using = com.voltcanary.common.web.DashboardCadenceSourceJsonDeserializer.class
        )
        @com.fasterxml.jackson.databind.annotation.JsonSerialize(
            using = com.voltcanary.common.web.DashboardCadenceSourceJsonSerializer.class
        )
        DashboardCadenceSource cadenceSource,
        @com.fasterxml.jackson.databind.annotation.JsonDeserialize(
            using = com.voltcanary.common.web.DashboardFreshnessPolicyJsonDeserializer.class
        )
        DashboardFreshnessPolicy sourcePolicy,
        Instant updatedAt,
        List<EnergyMeterDefinition> energyMeters
    ) {
        public DeviceEntry(
            UUID id,
            String name,
            String type,
            UUID locationId,
            DeviceStatus registrationStatus,
            Long cadenceSeconds,
            DashboardCadenceSource cadenceSource,
            DashboardFreshnessPolicy sourcePolicy,
            Instant updatedAt
        ) {
            this(
                id,
                name,
                type,
                locationId,
                registrationStatus,
                cadenceSeconds,
                cadenceSource,
                sourcePolicy,
                updatedAt,
                List.of()
            );
        }
    }

    public record LocationEntry(UUID id, String name, UUID parentId, List<String> tags) {}
}

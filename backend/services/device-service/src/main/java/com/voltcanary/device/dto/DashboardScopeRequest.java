package com.voltcanary.device.dto;

import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import com.voltcanary.device.domain.DashboardScopeSelection;
import java.util.Set;
import java.util.UUID;

public record DashboardScopeRequest(
    @com.fasterxml.jackson.databind.annotation.JsonDeserialize(
        using = com.voltcanary.common.web.DashboardScopeModeJsonDeserializer.class
    )
    DashboardScopeMode mode,
    Set<UUID> deviceIds,
    Set<UUID> locationIds,
    boolean includeSubtree,
    Set<String> deviceTypes,
    Set<String> locationTags,
    UUID workspaceId,
    UUID accountId,
    @com.fasterxml.jackson.databind.annotation.JsonDeserialize(
        using = com.voltcanary.common.web.ResourceActionJsonDeserializer.class
    )
    @com.fasterxml.jackson.databind.annotation.JsonSerialize(
        using = com.voltcanary.common.web.ResourceActionJsonSerializer.class
    )
    com.voltcanary.common.security.ResourceAction action
) {
    public DashboardScopeRequest(
        DashboardScopeMode mode,
        Set<UUID> deviceIds,
        Set<UUID> locationIds,
        boolean includeSubtree,
        Set<String> deviceTypes,
        Set<String> locationTags
    ) {
        this(
            mode,
            deviceIds,
            locationIds,
            includeSubtree,
            deviceTypes,
            locationTags,
            null,
            null,
            null
        );
    }

    public DashboardScopeRequest {
        mode = mode == null ? DashboardScopeMode.ALL : mode;
        deviceIds = deviceIds == null ? Set.of() : Set.copyOf(deviceIds);
        locationIds = locationIds == null ? Set.of() : Set.copyOf(locationIds);
        deviceTypes = deviceTypes == null ? Set.of() : Set.copyOf(deviceTypes);
        locationTags = locationTags == null ? Set.of() : Set.copyOf(locationTags);
    }

    public DashboardScopeSelection selection() {
        return new DashboardScopeSelection(
            mode,
            deviceIds,
            locationIds,
            includeSubtree,
            deviceTypes,
            locationTags
        );
    }
}

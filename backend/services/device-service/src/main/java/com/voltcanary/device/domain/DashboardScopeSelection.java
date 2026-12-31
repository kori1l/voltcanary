package com.voltcanary.device.domain;

import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import java.util.Set;
import java.util.UUID;

/** Which devices of an account a dashboard asks for. An empty set does not restrict. */
public record DashboardScopeSelection(
    DashboardScopeMode mode,
    Set<UUID> deviceIds,
    Set<UUID> locationIds,
    boolean includeSubtree,
    Set<String> deviceTypes,
    Set<String> locationTags
) {}

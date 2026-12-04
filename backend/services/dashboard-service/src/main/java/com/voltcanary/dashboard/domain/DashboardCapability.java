package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Grantable dashboard capabilities; resource access and owner-only deletion remain independent. */
public enum DashboardCapability {
    VIEW(DashboardPermission.VIEW),
    EDIT(DashboardPermission.EDIT),
    PUBLISH(DashboardPermission.PUBLISH),
    MANAGE_SHARING(DashboardPermission.MANAGE_SHARING),
    ARCHIVE(DashboardPermission.ARCHIVE),
    COPY(DashboardPermission.COPY),
    HISTORY(DashboardPermission.HISTORY),
    EXPORT(DashboardPermission.EXPORT);

    private final DashboardPermission permission;
    private static final List<DashboardCapability> ALL_SORTED = Arrays.stream(values())
        .sorted(Comparator.comparing(DashboardCapability::name))
        .toList();

    DashboardCapability(DashboardPermission permission) {
        this.permission = permission;
    }

    public DashboardPermission permission() {
        return permission;
    }

    public static List<DashboardCapability> allSorted() {
        return ALL_SORTED;
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static DashboardCapability fromWire(String value) {
        return valueOf(value);
    }
}

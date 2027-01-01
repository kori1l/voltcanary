package com.voltcanary.dashboard.query;

import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import com.voltcanary.dashboard.contract.QueryTypes.Config;
import com.voltcanary.dashboard.contract.QueryTypes.Frame;
import com.voltcanary.dashboard.contract.QueryTypes.Manifest;
import com.voltcanary.dashboard.contract.QueryTypes.Scope;
import com.voltcanary.dashboard.domain.DashboardDefinition.Widget;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.DeviceTypeCodes;
import com.voltcanary.dashboard.domain.WidgetLimits;
import com.voltcanary.dashboard.domain.WidgetType;
import com.voltcanary.dashboard.port.DashboardEvidenceReads;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.ScopeSnapshot;
import java.time.Duration;
import java.time.Instant;
import java.util.stream.Collectors;

/** What a widget type demands of its resolved scope, its settings and its period. */
final class WidgetQueryRules {

    private static final int SINGLE_DEVICE = 1;

    private WidgetQueryRules() {}

    static void requireScope(Widget widget, Manifest manifest, Scope binding, ScopeSnapshot scope) {
        if (scope.deniedBindingCount() > 0) {
            throw new DashboardFailure(
                DashboardFailureCode.NO_ACCESS,
                "Resource binding is no longer accessible"
            );
        }
        if (binding.mode() == DashboardScopeMode.UNBOUND) {
            throw new DashboardFailure(
                DashboardFailureCode.UNBOUND_RESOURCE,
                "No equipment is bound; unavailable measurements are not inferred"
            );
        }
        if (
            manifest.maxDetailDevices() > 0 && scope.evaluatedCount() > manifest.maxDetailDevices()
        ) {
            throw new DashboardFailure(
                DashboardFailureCode.LIMIT_EXCEEDED,
                "Detail scope exceeds the widget device limit"
            );
        }
        if (
            widget.kind().showsPositions() &&
            scope
                .devices()
                .stream()
                .anyMatch(device -> !DeviceTypeCodes.VEHICLE.equals(device.type()))
        ) {
            throw new DashboardFailure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Vehicle map requires a VEHICLE device"
            );
        }
    }

    static void requireContent(Widget widget, Config config, ScopeSnapshot scope) {
        switch (widget.kind()) {
            case LATEST_VALUE -> require(
                scope.evaluatedCount() == SINGLE_DEVICE && config.metric() != null,
                "Latest value requires one device and a metric"
            );
            case METRIC_SUMMARY -> require(config.metric() != null, "Summary requires a metric");
            case TIME_SERIES -> require(
                !config.series().isEmpty(),
                "Select at least one typed series"
            );
            case CONTEXT_NOTE -> requireNote(widget);
            default -> {
            }
        }
    }

    static void requirePeriod(WidgetType type, Frame frame, Instant asOf) {
        require(
            type == WidgetType.MAINTENANCE_AGENDA || !frame.to().isAfter(asOf),
            "Future intervals are available only for maintenance"
        );
        if (
            type.showsPositions() &&
            Duration.between(frame.from(), frame.to()).compareTo(
                WidgetLimits.MAX_POSITION_HISTORY
            ) > 0
        ) {
            throw new DashboardFailure(
                DashboardFailureCode.LIMIT_EXCEEDED,
                "Vehicle history supports at most " +
                    WidgetLimits.MAX_POSITION_HISTORY.toHours() +
                    " hours; narrow the period"
            );
        }
    }

    /** A workspace reader sees only the granted series; a private binding must be complete. */
    static Config authorizedSeries(WidgetType type, Config config, ScopeSnapshot scope) {
        var allowed = scope
            .devices()
            .stream()
            .map(DashboardEvidenceReads.Device::id)
            .collect(Collectors.toSet());
        Config visible = config;
        if (scope.workspaceId() != null) {
            visible = config.withSeries(
                config
                    .series()
                    .stream()
                    .filter(series -> allowed.contains(series.deviceId()))
                    .toList()
            );
            if (type == WidgetType.TIME_SERIES && visible.series().isEmpty()) {
                throw new DashboardFailure(
                    DashboardFailureCode.NO_ACCESS,
                    "Current series capabilities are unavailable"
                );
            }
        }
        if (
            visible
                .series()
                .stream()
                .anyMatch(series -> !allowed.contains(series.deviceId()))
        ) {
            throw new DashboardFailure(
                DashboardFailureCode.NO_ACCESS,
                "Series binding is outside the resolved scope"
            );
        }
        return visible;
    }

    private static void requireNote(Widget widget) {
        if (
            widget.payload() != null &&
            widget.payload().path("text").asText().length() > WidgetLimits.MAX_NOTE_CHARACTERS
        ) {
            throw new DashboardFailure(
                DashboardFailureCode.LIMIT_EXCEEDED,
                "Notes are limited to " + WidgetLimits.MAX_NOTE_CHARACTERS + " characters"
            );
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new DashboardFailure(DashboardFailureCode.VALIDATION_ERROR, message);
        }
    }
}

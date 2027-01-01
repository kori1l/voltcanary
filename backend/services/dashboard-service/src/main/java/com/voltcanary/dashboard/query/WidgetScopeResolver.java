package com.voltcanary.dashboard.query;

import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.dashboard.contract.QueryTypes.Scope;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.WidgetType;
import com.voltcanary.dashboard.port.DashboardEvidenceReads;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.ScopeSnapshot;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class WidgetScopeResolver {

    private final DashboardEvidenceReads reads;

    public ScopeSnapshot resolve(
        String authorization,
        DashboardActor actor,
        Scope dashboard,
        Scope runtime,
        Scope widget,
        Map<Scope, ScopeSnapshot> memo
    ) {
        return resolve(authorization, actor, dashboard, runtime, widget, memo, false);
    }

    public ScopeSnapshot resolve(
        String authorization,
        DashboardActor actor,
        Scope dashboard,
        Scope runtime,
        Scope widget,
        Map<Scope, ScopeSnapshot> memo,
        boolean enforceRuntime
    ) {
        if (dashboard.workspaceId() != null) {
            runtime = collaboration(runtime, dashboard);
            widget = collaboration(widget, dashboard);
        }
        Scope start = narrowest(dashboard, runtime, widget);
        ScopeSnapshot snapshot = load(authorization, actor, start, memo);
        LinkedHashSet<UUID> ids = new LinkedHashSet<>();
        snapshot.devices().forEach(device -> ids.add(device.id()));
        for (Scope restriction : List.of(
            dashboard,
            widget.mode() == DashboardScopeMode.FIXED && !enforceRuntime ? Scope.all() : runtime,
            widget
        )) {
            if (restriction.equals(start) || restriction.mode() == DashboardScopeMode.ALL) {
                continue;
            }
            if (restriction.mode() == DashboardScopeMode.UNBOUND) {
                ids.clear();
                continue;
            }
            var candidates = new TreeSet<>(ids);
            if (!restriction.deviceIds().isEmpty()) {
                candidates.retainAll(restriction.deviceIds());
            }
            if (candidates.isEmpty()) {
                ids.clear();
                continue;
            }
            Scope narrowed = new Scope(
                DashboardScopeMode.FIXED,
                candidates,
                restriction.locationIds(),
                restriction.includeSubtree(),
                restriction.deviceTypes(),
                restriction.locationTags(),
                start.workspaceId(),
                start.accountId()
            );
            ScopeSnapshot allowed = load(authorization, actor, narrowed, memo);
            var allowedIds = allowed
                .devices()
                .stream()
                .map(DashboardEvidenceReads.Device::id)
                .collect(Collectors.toSet());
            ids.retainAll(allowedIds);
            if (allowed.deniedBindingCount() > 0) {
                throw new DashboardFailure(
                    DashboardFailureCode.NO_ACCESS,
                    "Resource binding is no longer accessible"
                );
            }
        }
        var devices = snapshot
            .devices()
            .stream()
            .filter(device -> ids.contains(device.id()))
            .toList();
        return new ScopeSnapshot(
            actor.userId(),
            snapshot.accountId(),
            snapshot.workspaceId() == null ? snapshot.requestedCount() : devices.size(),
            devices.size(),
            snapshot.deniedBindingCount(),
            devices,
            snapshot.locations(),
            snapshot.deviceTagsSupported(),
            snapshot.resolvedAt(),
            snapshot.workspaceId(),
            snapshot.authorizationFingerprint()
        );
    }

    /** A fixed panel for one device must not read the whole fleet first. */
    private static Scope narrowest(Scope dashboard, Scope runtime, Scope widget) {
        if (
            widget.mode() == DashboardScopeMode.FIXED || widget.mode() == DashboardScopeMode.UNBOUND
        ) {
            return widget;
        }
        if (!runtime.deviceIds().isEmpty()) {
            return runtime;
        }
        if (!widget.deviceIds().isEmpty()) {
            return widget;
        }
        if (runtime.mode() != DashboardScopeMode.ALL) {
            return runtime;
        }
        if (widget.mode() != DashboardScopeMode.ALL) {
            return widget;
        }
        return dashboard;
    }

    private Scope collaboration(Scope value, Scope dashboard) {
        return new Scope(
            value.mode(),
            value.deviceIds(),
            value.locationIds(),
            value.includeSubtree(),
            value.deviceTypes(),
            value.locationTags(),
            dashboard.workspaceId(),
            dashboard.accountId()
        );
    }

    /** Keeps the devices for which the reader holds every permission that the widget needs. */
    public ScopeSnapshot capabilities(
        String authorization,
        DashboardActor actor,
        ScopeSnapshot snapshot,
        WidgetType type
    ) {
        if (snapshot.workspaceId() == null) {
            return snapshot;
        }
        Set<UUID> ids = snapshot
            .devices()
            .stream()
            .map(DashboardEvidenceReads.Device::id)
            .collect(Collectors.toSet());
        StringBuilder fingerprint = new StringBuilder(
            String.valueOf(snapshot.authorizationFingerprint())
        );
        for (ResourceAction action : requiredActions(type)) {
            var allowed = reads.scopeForAction(
                authorization,
                actor,
                granted(snapshot, ids),
                action
            );
            ids.retainAll(
                allowed
                    .devices()
                    .stream()
                    .map(DashboardEvidenceReads.Device::id)
                    .collect(Collectors.toSet())
            );
            fingerprint.append(':').append(allowed.authorizationFingerprint());
        }
        if (ids.isEmpty() && type != WidgetType.CONTEXT_NOTE) {
            throw new DashboardFailure(
                DashboardFailureCode.NO_ACCESS,
                "Current resource capabilities are unavailable"
            );
        }
        return narrowed(actor, snapshot, ids, fingerprint.toString());
    }

    private static List<ResourceAction> requiredActions(WidgetType type) {
        return switch (type) {
            case INCIDENT_LIST -> List.of(ResourceAction.INCIDENT_READ);
            case MAINTENANCE_AGENDA -> List.of(ResourceAction.MAINTENANCE_READ);
            case RISK_LIST -> List.of(ResourceAction.ANALYTICS_READ);
            case PREDICTION_EVIDENCE -> List.of(
                ResourceAction.ANALYTICS_READ,
                ResourceAction.ML_READ
            );
            case ESTIMATED_COST -> List.of(
                ResourceAction.TELEMETRY_READ,
                ResourceAction.TARIFF_READ
            );
            case UPTIME_OR_CYCLE -> List.of(
                ResourceAction.TELEMETRY_READ,
                ResourceAction.OPERATIONAL_READ
            );
            case QUALITY_AND_FRESHNESS -> List.of(
                ResourceAction.TELEMETRY_READ,
                ResourceAction.ANALYTICS_READ
            );
            case LOCATION_MATRIX -> List.of(
                ResourceAction.TELEMETRY_READ,
                ResourceAction.ANALYTICS_READ,
                ResourceAction.INCIDENT_READ
            );
            case CONTEXT_NOTE -> List.of();
            default -> List.of(ResourceAction.TELEMETRY_READ);
        };
    }

    private static Scope granted(ScopeSnapshot snapshot, Set<UUID> ids) {
        return new Scope(
            ids.isEmpty() ? DashboardScopeMode.UNBOUND : DashboardScopeMode.FIXED,
            ids,
            Set.of(),
            false,
            Set.of(),
            Set.of(),
            snapshot.workspaceId(),
            snapshot.accountId()
        );
    }

    private static ScopeSnapshot narrowed(
        DashboardActor actor,
        ScopeSnapshot snapshot,
        Set<UUID> ids,
        String fingerprint
    ) {
        var devices = snapshot
            .devices()
            .stream()
            .filter(device -> ids.contains(device.id()))
            .toList();
        var locations = devices
            .stream()
            .map(DashboardEvidenceReads.Device::locationId)
            .collect(Collectors.toSet());
        return new ScopeSnapshot(
            actor.userId(),
            snapshot.accountId(),
            devices.size(),
            devices.size(),
            0,
            devices,
            snapshot
                .locations()
                .stream()
                .filter(location -> locations.contains(location.id()))
                .toList(),
            false,
            snapshot.resolvedAt(),
            snapshot.workspaceId(),
            fingerprint
        );
    }

    private ScopeSnapshot load(
        String authorization,
        DashboardActor actor,
        Scope scope,
        Map<Scope, ScopeSnapshot> memo
    ) {
        return memo.computeIfAbsent(scope, ignored -> {
            ScopeSnapshot result = reads.scope(authorization, actor, scope);
            if (
                !actor.userId().equals(result.userId()) ||
                !(scope.workspaceId() == null ? actor.accountId() : scope.accountId()).equals(
                    result.accountId()
                ) ||
                result.devices().size() != result.evaluatedCount() ||
                result
                    .devices()
                    .stream()
                    .map(DashboardEvidenceReads.Device::id)
                    .distinct()
                    .count() != result.devices().size()
            ) {
                throw new DashboardFailure(
                    DashboardFailureCode.INVALID_READ_RESPONSE,
                    "Owner scope response is inconsistent"
                );
            }
            if (result.evaluatedCount() > 500) {
                throw new DashboardFailure(
                    DashboardFailureCode.LIMIT_EXCEEDED,
                    "Scope exceeds 500 devices"
                );
            }
            return result;
        });
    }
}

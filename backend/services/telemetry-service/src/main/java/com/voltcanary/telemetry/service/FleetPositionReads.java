package com.voltcanary.telemetry.service;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.DashboardPositionReadRequest;
import com.voltcanary.common.web.VehiclePositionTargets;
import com.voltcanary.telemetry.domain.PositionReadPolicy;
import com.voltcanary.telemetry.domain.PositionTarget;
import com.voltcanary.telemetry.domain.TelemetryFailure;
import com.voltcanary.telemetry.dto.PositionEvidence;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Checks the whole request before the first position is read. */
@Service
@RequiredArgsConstructor
public class FleetPositionReads {

    private final DashboardScopes scopes;
    private final PositionSources sources;
    private final PositionReads reads;

    /** @param asOf null means the current time */
    public List<PositionEvidence.Latest> latest(
        String user,
        List<VehiclePositionTargets.Target> targets,
        Instant asOf
    ) {
        if (
            targets == null ||
            targets.isEmpty() ||
            targets.size() > PositionReadPolicy.MAX_FLEET_TARGETS ||
            targets
                .stream()
                .anyMatch(
                    target ->
                        target == null || target.deviceId() == null || target.sourceId() == null
                )
        ) {
            throw new ApplicationFailure(
                TelemetryFailure.FLEET_TARGETS_INVALID,
                "Fleet requires 1–100 bound targets"
            );
        }
        sources.requireFleet(user, targets);
        return reads.latest(
            targets
                .stream()
                .map(target -> new PositionTarget(target.deviceId(), target.sourceId()))
                .toList(),
            asOf
        );
    }

    public PositionEvidence.Fleet dashboardFleet(
        String token,
        String authorization,
        DashboardPositionReadRequest request
    ) {
        Map<UUID, String> targets = request.vehicleSources();
        if (
            request.deviceId() != null ||
            request.sourceId() != null ||
            targets.isEmpty() ||
            targets.size() > PositionReadPolicy.MAX_DASHBOARD_FLEET_TARGETS ||
            request.scope().deviceIds() == null ||
            !targets.keySet().equals(Set.copyOf(request.scope().deviceIds())) ||
            targets
                .values()
                .stream()
                .anyMatch(
                    source ->
                        source == null ||
                        source.isBlank() ||
                        source.length() > PositionReadPolicy.MAX_SOURCE_ID_LENGTH
                )
        ) {
            throw new ApplicationFailure(
                TelemetryFailure.POSITION_SCOPE_MISMATCH,
                "Fleet position targets must match scope"
            );
        }
        if (
            !scopes.authorize(token, authorization, request.scope()).containsAll(targets.keySet())
        ) {
            throw new ApplicationFailure(
                TelemetryFailure.POSITION_ACCESS_DENIED,
                "Fleet position access denied"
            );
        }
        targets.forEach(sources::require);
        var time = request.scope().time();
        return reads.fleetEvidence(targets, time.from(), time.to(), time.asOf());
    }

    public PositionEvidence.Evidence dashboardDevice(
        String token,
        String authorization,
        DashboardPositionReadRequest request
    ) {
        if (
            request == null ||
            request.scope() == null ||
            request.deviceId() == null ||
            !request.scope().deviceIds().equals(List.of(request.deviceId()))
        ) {
            throw new ApplicationFailure(
                TelemetryFailure.POSITION_SCOPE_MISMATCH,
                "Exactly one position device is required"
            );
        }
        if (!scopes.authorize(token, authorization, request.scope()).contains(request.deviceId())) {
            throw new ApplicationFailure(
                TelemetryFailure.POSITION_ACCESS_DENIED,
                "Position resource access denied"
            );
        }
        sources.require(request.deviceId(), request.sourceId());
        var time = request.scope().time();
        return reads.evidence(
            request.deviceId(),
            request.sourceId(),
            time.from(),
            time.to(),
            time.asOf()
        );
    }
}

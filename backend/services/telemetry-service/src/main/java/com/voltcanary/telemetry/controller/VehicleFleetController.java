package com.voltcanary.telemetry.controller;

import com.voltcanary.common.web.VehiclePositionTargets;
import com.voltcanary.telemetry.dto.PositionEvidence;
import com.voltcanary.telemetry.service.FleetPositionReads;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class VehicleFleetController {

    private final FleetPositionReads fleets;

    public record Request(List<VehiclePositionTargets.Target> targets, Instant asOf) {}

    @PostMapping("/telemetry/vehicles/positions")
    public List<PositionEvidence.Latest> latest(
        @RequestBody Request request,
        @RequestHeader(value = "X-User-Id", required = false) String user,
        @RequestHeader(value = "X-Correlation-Id", required = false) String correlation
    ) {
        return fleets.latest(user, request.targets(), request.asOf());
    }
}

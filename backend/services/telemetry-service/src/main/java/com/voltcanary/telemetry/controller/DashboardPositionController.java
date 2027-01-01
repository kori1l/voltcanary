package com.voltcanary.telemetry.controller;

import com.voltcanary.common.web.DashboardPositionReadRequest;
import com.voltcanary.telemetry.service.FleetPositionReads;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class DashboardPositionController {

    private final FleetPositionReads positions;

    /** Answers with a fleet when the request names vehicle sources, otherwise with one device. */
    @PostMapping("/internal/dashboard/positions")
    public Object read(
        @RequestHeader(value = "X-Internal-Service-Token", required = false) String token,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody DashboardPositionReadRequest request
    ) {
        return request != null && request.scope() != null && request.vehicleSources() != null
            ? positions.dashboardFleet(token, authorization, request)
            : positions.dashboardDevice(token, authorization, request);
    }
}

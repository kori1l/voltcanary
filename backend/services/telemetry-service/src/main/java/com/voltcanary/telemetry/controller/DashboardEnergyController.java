package com.voltcanary.telemetry.controller;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.web.DashboardEnergyBatchReadRequest;
import com.voltcanary.common.web.DashboardEnergyReadRequest;
import com.voltcanary.telemetry.service.DashboardScopes;
import com.voltcanary.telemetry.service.EnergyPeriodReadService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
public class DashboardEnergyController {

    private final DashboardScopes access;
    private final EnergyPeriodReadService energy;

    @PostMapping("/internal/dashboard/energy")
    public ObjectNode read(
        @RequestHeader(value = "X-Internal-Service-Token", required = false) String token,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody DashboardEnergyReadRequest request
    ) {
        if (request == null) {
            throw new ResponseStatusException(
                HttpStatus.UNPROCESSABLE_CONTENT,
                "Energy scope is required"
            );
        }
        return energy.read(request, access.renewedScope(token, authorization, request.scope()));
    }

    @PostMapping("/internal/dashboard/energy-validation")
    public ObjectNode validate(
        @RequestHeader(value = "X-Internal-Service-Token", required = false) String token,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody DashboardEnergyReadRequest request
    ) {
        if (request == null) {
            throw new ResponseStatusException(
                HttpStatus.UNPROCESSABLE_CONTENT,
                "Energy scope is required"
            );
        }
        return energy.validate(request, access.renewedScope(token, authorization, request.scope()));
    }

    @PostMapping("/internal/dashboard/energy-batch")
    public ObjectNode batch(
        @RequestHeader(value = "X-Internal-Service-Token", required = false) String token,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody DashboardEnergyBatchReadRequest request
    ) {
        if (request == null || request.scope() == null) {
            throw new ResponseStatusException(
                HttpStatus.UNPROCESSABLE_CONTENT,
                "Energy scope is required"
            );
        }
        return energy.readBatch(
            request,
            access.renewedScope(token, authorization, request.scope())
        );
    }
}

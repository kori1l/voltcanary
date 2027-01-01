package com.voltcanary.telemetry.controller;

import com.voltcanary.telemetry.config.TelemetryValidationProperties;
import com.voltcanary.telemetry.dto.IntervalEvidence;
import com.voltcanary.telemetry.dto.SourceEvidence;
import com.voltcanary.telemetry.service.TelemetryAccessService;
import com.voltcanary.telemetry.service.TelemetryEvidenceService;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Read-only facts used to confirm a connection and to explain a stated interval. */
@RestController
@RequestMapping("/telemetry/devices/{deviceId}")
@RequiredArgsConstructor
public class TelemetryEvidenceController {

    private final TelemetryEvidenceService evidence;
    private final TelemetryAccessService access;
    private final TelemetryValidationProperties validation;

    @GetMapping("/sources/{dataSourceId}/evidence")
    public SourceEvidence source(
        @PathVariable("deviceId") UUID deviceId,
        @PathVariable("dataSourceId") UUID dataSourceId,
        @RequestParam("configVersion") long configVersion,
        @RequestHeader(value = "X-User-Id", required = false) String userId,
        @RequestHeader(value = "X-User-Role", required = false) String role,
        @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId,
        @RequestHeader(value = "X-Internal-Service-Token", required = false) String serviceToken
    ) {
        access.requireReadAccess(deviceId, userId, role, correlationId, serviceToken);
        return evidence.source(deviceId, dataSourceId, configVersion);
    }

    @GetMapping("/readings/interval")
    public IntervalEvidence interval(
        @PathVariable("deviceId") UUID deviceId,
        @RequestParam("metric") String metric,
        @RequestParam("from") Instant from,
        @RequestParam("to") Instant to,
        @RequestParam(value = "threshold", required = false) Double threshold,
        @RequestHeader(value = "X-User-Id", required = false) String userId,
        @RequestHeader(value = "X-User-Role", required = false) String role,
        @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId,
        @RequestHeader(value = "X-Internal-Service-Token", required = false) String serviceToken
    ) {
        access.requireReadAccess(deviceId, userId, role, correlationId, serviceToken);
        if (
            metric.isBlank() ||
            !from.isBefore(to) ||
            Duration.between(from, to).compareTo(validation.getMaxChartRange()) > 0 ||
            (threshold != null && !Double.isFinite(threshold))
        ) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid evidence interval");
        }
        return evidence.interval(deviceId, metric, from, to, threshold);
    }
}

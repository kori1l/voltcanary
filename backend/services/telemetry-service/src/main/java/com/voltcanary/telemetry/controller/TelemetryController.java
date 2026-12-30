package com.voltcanary.telemetry.controller;

import com.voltcanary.telemetry.dto.ObservationFreshness;
import com.voltcanary.telemetry.config.TelemetryValidationProperties;
import com.voltcanary.telemetry.dto.TelemetryChartResponse;
import com.voltcanary.telemetry.dto.TelemetryEnvelopeResponse;
import com.voltcanary.telemetry.dto.TelemetryExportResponse;
import com.voltcanary.telemetry.dto.TelemetryLatestResponse;
import com.voltcanary.telemetry.dto.TelemetryMetricResponse;
import com.voltcanary.telemetry.dto.TelemetryQualityResponse;
import com.voltcanary.telemetry.service.TelemetryAccessService;
import com.voltcanary.telemetry.service.TelemetryQueryService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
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

@RestController
@RequestMapping({ "/telemetry/devices/{deviceId}", "/internal/telemetry/devices/{deviceId}" })
@RequiredArgsConstructor
public class TelemetryController {

    private static final int MAX_ENVELOPE_BUCKETS = 250;

    private static final int DEFAULT_EXPORT_PAGE_SIZE = 500;
    private static final int DEFAULT_ENVELOPE_BUCKETS = 200;

    private final TelemetryQueryService telemetryQueryService;
    private final TelemetryAccessService telemetryAccessService;
    private final TelemetryValidationProperties validationProperties;

    @GetMapping("/freshness")
    public ObservationFreshness freshness(
        @PathVariable("deviceId") UUID deviceId,
        @RequestParam("accountId") UUID accountId,
        @RequestParam("dataSourceId") UUID dataSourceId,
        @RequestParam("configVersion") long configVersion,
        @RequestParam("metric") String metric,
        @RequestHeader(value = "X-User-Id", required = false) String userId,
        @RequestHeader(value = "X-User-Role", required = false) String role,
        @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId,
        @RequestHeader(value = "X-Internal-Service-Token", required = false) String internalServiceToken
    ) {
        telemetryAccessService.requireReadAccess(deviceId, userId, role, correlationId, internalServiceToken);
        return telemetryQueryService.freshness(accountId, deviceId, dataSourceId, configVersion, metric);
    }

    @GetMapping("/readings")
    public TelemetryChartResponse readings(
        @PathVariable("deviceId") UUID deviceId,
        @RequestParam("metric") String metric,
        @RequestParam(value = "from", required = false) Instant from,
        @RequestParam(value = "to", required = false) Instant to,
        @RequestParam(value = "interval", required = false) String interval,
        @RequestHeader(value = "X-User-Id", required = false) String userId,
        @RequestHeader(value = "X-User-Role", required = false) String role,
        @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId,
        @RequestHeader(
            value = "X-Internal-Service-Token",
            required = false
        ) String internalServiceToken
    ) {
        telemetryAccessService.requireReadAccess(
            deviceId,
            userId,
            role,
            correlationId,
            internalServiceToken
        );
        Instant effectiveTo = to == null ? Instant.now() : to;
        Instant effectiveFrom =
            from == null ? effectiveTo.minus(validationProperties.getMaxChartRange()) : from;
        requireAcceptedRange(effectiveFrom, effectiveTo);
        return telemetryQueryService.chart(deviceId, metric, effectiveFrom, effectiveTo, interval);
    }

    @GetMapping("/readings/export")
    public TelemetryExportResponse exportReadings(
        @PathVariable("deviceId") UUID deviceId,
        @RequestParam("metric") String metric,
        @RequestParam("from") Instant from,
        @RequestParam("to") Instant to,
        @RequestParam(value = "cursor", required = false) Instant cursor,
        @RequestParam(value = "cursorSourceId", required = false) String cursorSourceId,
        @RequestParam(
            value = "limit",
            required = false,
            defaultValue = "" + DEFAULT_EXPORT_PAGE_SIZE
        ) int limit,
        @RequestHeader(value = "X-User-Id", required = false) String userId,
        @RequestHeader(value = "X-User-Role", required = false) String role,
        @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId,
        @RequestHeader(
            value = "X-Internal-Service-Token",
            required = false
        ) String internalServiceToken
    ) {
        telemetryAccessService.requireReadAccess(
            deviceId,
            userId,
            role,
            correlationId,
            internalServiceToken
        );
        requireAcceptedRange(from, to);
        int effectiveLimit = Math.max(
            1,
            Math.min(limit, validationProperties.getMaxExportPageSize())
        );
        return telemetryQueryService.export(
            deviceId,
            metric,
            from,
            to,
            cursor,
            cursorSourceId,
            effectiveLimit
        );
    }

    @GetMapping("/readings/envelope")
    public TelemetryEnvelopeResponse envelope(
        @PathVariable("deviceId") UUID deviceId,
        @RequestParam("metric") String metric,
        @RequestParam("from") Instant from,
        @RequestParam("to") Instant to,
        @RequestParam(value = "buckets", defaultValue = "" + DEFAULT_ENVELOPE_BUCKETS) int buckets,
        @RequestHeader(value = "X-User-Id", required = false) String userId,
        @RequestHeader(value = "X-User-Role", required = false) String role,
        @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId,
        @RequestHeader(
            value = "X-Internal-Service-Token",
            required = false
        ) String internalServiceToken
    ) {
        telemetryAccessService.requireReadAccess(
            deviceId,
            userId,
            role,
            correlationId,
            internalServiceToken
        );
        requireAcceptedRange(from, to);
        if (buckets < 1 || buckets > MAX_ENVELOPE_BUCKETS) throw new ResponseStatusException(
            HttpStatus.BAD_REQUEST,
            "buckets must be between 1 and 250"
        );
        return telemetryQueryService.envelope(deviceId, metric, from, to, buckets);
    }

    @GetMapping("/latest")
    public TelemetryLatestResponse latest(
        @PathVariable("deviceId") UUID deviceId,
        @RequestParam(value = "metric", required = false) String metric,
        @RequestHeader(value = "X-User-Id", required = false) String userId,
        @RequestHeader(value = "X-User-Role", required = false) String role,
        @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId,
        @RequestHeader(
            value = "X-Internal-Service-Token",
            required = false
        ) String internalServiceToken
    ) {
        telemetryAccessService.requireReadAccess(
            deviceId,
            userId,
            role,
            correlationId,
            internalServiceToken
        );
        if (metric != null && metric.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Metric must not be blank");
        }
        return telemetryQueryService
            .latestMeasurements(deviceId, metric)
            .orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "No telemetry for device")
            );
    }

    @GetMapping("/quality")
    public List<TelemetryQualityResponse> quality(
        @PathVariable("deviceId") UUID deviceId,
        @RequestHeader(value = "X-User-Id", required = false) String userId,
        @RequestHeader(value = "X-User-Role", required = false) String role,
        @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId,
        @RequestHeader(
            value = "X-Internal-Service-Token",
            required = false
        ) String internalServiceToken
    ) {
        telemetryAccessService.requireReadAccess(
            deviceId,
            userId,
            role,
            correlationId,
            internalServiceToken
        );
        return telemetryQueryService.getQuality(deviceId);
    }

    @GetMapping("/metrics")
    public List<TelemetryMetricResponse> metrics(
        @PathVariable("deviceId") UUID deviceId,
        @RequestParam(value = "from", required = false) Instant from,
        @RequestParam(value = "to", required = false) Instant to,
        @RequestHeader(value = "X-User-Id", required = false) String userId,
        @RequestHeader(value = "X-User-Role", required = false) String role,
        @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId,
        @RequestHeader(
            value = "X-Internal-Service-Token",
            required = false
        ) String internalServiceToken
    ) {
        telemetryAccessService.requireReadAccess(
            deviceId,
            userId,
            role,
            correlationId,
            internalServiceToken
        );
        if (from == null && to == null) return telemetryQueryService.getMetrics(deviceId);
        Instant effectiveTo = to == null ? Instant.now() : to;
        Instant effectiveFrom =
            from == null ? effectiveTo.minus(validationProperties.getMaxChartRange()) : from;
        requireAcceptedRange(effectiveFrom, effectiveTo);
        return telemetryQueryService.getMetrics(deviceId, effectiveFrom, effectiveTo);
    }

    private void requireAcceptedRange(Instant from, Instant to) {
        if (from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from must be before to");
        }
        Duration range = Duration.between(from, to);
        if (range.compareTo(validationProperties.getMaxChartRange()) > 0) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Telemetry query range exceeds configured limit"
            );
        }
    }
}

package com.voltcanary.telemetry.controller;

import com.voltcanary.common.web.InternalServiceToken;
import com.voltcanary.telemetry.dto.DeviceMetricsResponse;
import com.voltcanary.telemetry.dto.TelemetryBatchRequests;
import com.voltcanary.telemetry.dto.TelemetryChartResponse;
import com.voltcanary.telemetry.service.TelemetryBatchReads;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Internal batch form of the metric and reading routes of one device. */
@RestController
@RequestMapping("/internal/telemetry")
@RequiredArgsConstructor
public class TelemetryBatchController {

    private final TelemetryBatchReads reads;

    @PostMapping("/metrics")
    public List<DeviceMetricsResponse> metrics(
        @RequestHeader(value = InternalServiceToken.HEADER, required = false) String token,
        @RequestBody TelemetryBatchRequests.Metrics request
    ) {
        return reads.metrics(token, request);
    }

    @PostMapping("/readings")
    public List<TelemetryChartResponse> readings(
        @RequestHeader(value = InternalServiceToken.HEADER, required = false) String token,
        @RequestBody TelemetryBatchRequests.Readings request
    ) {
        return reads.readings(token, request);
    }
}

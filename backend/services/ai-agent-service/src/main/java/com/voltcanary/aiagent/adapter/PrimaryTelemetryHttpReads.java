package com.voltcanary.aiagent.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.port.PrimaryTelemetryReads;
import com.voltcanary.aiagent.port.TelemetryEvidenceReads;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.client.RestClient;

@RequiredArgsConstructor
public final class PrimaryTelemetryHttpReads
    implements PrimaryTelemetryReads, TelemetryEvidenceReads
{

    private final RestClient client;

    @Override
    public JsonNode metrics(UUID deviceId, String authorization) {
        return PlanningContextRead.read(
            client,
            "/telemetry/devices/" + deviceId + "/metrics",
            authorization,
            false
        );
    }

    @Override
    public JsonNode latest(UUID deviceId, String metric, String authorization) {
        String path =
            "/telemetry/devices/" +
            deviceId +
            "/latest?metric=" +
            URLEncoder.encode(metric, StandardCharsets.UTF_8);
        return PlanningContextRead.read(client, path, authorization, false);
    }

    @Override
    public JsonNode source(
        UUID deviceId,
        UUID dataSourceId,
        long configVersion,
        String authorization
    ) {
        String path =
            "/telemetry/devices/" +
            deviceId +
            "/sources/" +
            dataSourceId +
            "/evidence?configVersion=" +
            configVersion;
        return PlanningContextRead.read(client, path, authorization, false);
    }

    @Override
    public JsonNode interval(
        UUID deviceId,
        String metric,
        Instant from,
        Instant to,
        Double threshold,
        String authorization
    ) {
        String path =
            "/telemetry/devices/" +
            deviceId +
            "/readings/interval?metric=" +
            URLEncoder.encode(metric, StandardCharsets.UTF_8) +
            "&from=" +
            from +
            "&to=" +
            to +
            (threshold == null ? "" : "&threshold=" + threshold);
        return PlanningContextRead.read(client, path, authorization, false);
    }
}

package com.voltcanary.aiagent.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.port.PrimaryTelemetryReads;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.client.RestClient;

@RequiredArgsConstructor
public final class PrimaryTelemetryHttpReads implements PrimaryTelemetryReads {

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
            java.net.URLEncoder.encode(metric, java.nio.charset.StandardCharsets.UTF_8);
        return PlanningContextRead.read(client, path, authorization, false);
    }
}

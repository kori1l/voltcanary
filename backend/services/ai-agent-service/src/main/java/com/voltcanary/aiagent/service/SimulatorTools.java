package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.model.AgentAction;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.client.RestClient;

/** Sources, configurations and runs of simulated devices at their owning services. */
@RequiredArgsConstructor
public final class SimulatorTools {

    private final RestClient devices;
    private final RestClient simulator;
    private final DemoDeviceExecutor demoDevices;

    Map<String, Object> createDemoDevice(
        AgentAction action,
        String authorization,
        UUID userId,
        String idempotencyKey
    ) {
        return demoDevices.execute(action, authorization, userId, idempotencyKey);
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> createDataSource(
        AgentAction action,
        String authorization,
        Map<String, Object> outputs
    ) {
        Object deviceId = firstNonNull(
            action.parameters().get("deviceId"),
            outputs.get("deviceId")
        );
        if (deviceId == null || deviceId.toString().isBlank()) {
            throw new IllegalArgumentException("deviceId is required to create a data source");
        }
        Map<String, Object> response = postDataSource(
            deviceId,
            dataSourceBody(action.parameters()),
            authorization
        );
        return resultWith("dataSourceId", response.get("id"), "dataSource", response);
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> createSimulatorConfig(
        AgentAction action,
        String authorization,
        UUID userId,
        Map<String, Object> outputs
    ) {
        Object deviceId = firstNonNull(
            action.parameters().get("deviceId"),
            outputs.get("deviceId")
        );
        Object dataSourceId = firstNonNull(
            action.parameters().get("dataSourceId"),
            outputs.get("dataSourceId")
        );
        if (deviceId == null || dataSourceId == null) {
            throw new IllegalArgumentException(
                "deviceId and dataSourceId are required to create simulator config"
            );
        }
        Map<String, Object> response = putSimulatorConfig(
            deviceId,
            simulatorConfigBody(action.parameters(), dataSourceId, null),
            authorization,
            userId
        );
        return Map.of("simulatorConfig", response);
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> validateSimulatorYaml(
        AgentAction action,
        String authorization,
        Map<String, Object> outputs
    ) {
        Object deviceId = firstNonNull(
            action.parameters().get("deviceId"),
            outputs.get("deviceId"),
            new UUID(0, 0)
        );
        Map<String, Object> response = simulator
            .post()
            .uri("/simulation/devices/{deviceId}/config/validate", deviceId)
            .header("Authorization", authorization)
            .body(Map.of("yamlConfig", action.parameters().getOrDefault("yamlConfig", "")))
            .retrieve()
            .body(Map.class);
        return Map.of("validation", response);
    }

    Map<String, Object> startSimulation(
        AgentAction action,
        String authorization,
        UUID userId,
        Map<String, Object> outputs
    ) {
        Object deviceId = firstNonNull(
            action.parameters().get("deviceId"),
            outputs.get("deviceId")
        );
        if (deviceId == null || deviceId.toString().isBlank()) {
            throw new IllegalArgumentException("deviceId is required to start simulation");
        }
        return Map.of("simulationRun", startSimulationForDevice(deviceId, authorization, userId));
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> stopSimulation(
        AgentAction action,
        String authorization,
        Map<String, Object> outputs
    ) {
        Object deviceId = firstNonNull(
            action.parameters().get("deviceId"),
            outputs.get("deviceId")
        );
        if (deviceId == null || deviceId.toString().isBlank()) {
            throw new IllegalArgumentException("deviceId is required to stop simulation");
        }
        Map<String, Object> response = simulator
            .post()
            .uri("/simulation/devices/{deviceId}/stop", deviceId)
            .header("Authorization", authorization)
            .retrieve()
            .body(Map.class);
        return Map.of("simulationRun", response);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> postDataSource(
        Object deviceId,
        Map<String, Object> body,
        String authorization
    ) {
        return devices
            .post()
            .uri("/devices/{deviceId}/data-sources", deviceId)
            .header("Authorization", authorization)
            .body(body)
            .retrieve()
            .body(Map.class);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> putSimulatorConfig(
        Object deviceId,
        Map<String, Object> body,
        String authorization,
        UUID userId
    ) {
        return simulator
            .put()
            .uri("/simulation/devices/{deviceId}/config", deviceId)
            .header("Authorization", authorization)
            .header("X-User-Id", userId.toString())
            .body(body)
            .retrieve()
            .body(Map.class);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> startSimulationForDevice(
        Object deviceId,
        String authorization,
        UUID userId
    ) {
        return simulator
            .post()
            .uri("/simulation/devices/{deviceId}/start", deviceId)
            .header("Authorization", authorization)
            .header("X-User-Id", userId.toString())
            .retrieve()
            .body(Map.class);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> dataSourceBody(Map<String, Object> parameters) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sourceType", stringValue(parameters.get("sourceType"), "SIMULATOR"));
        body.put("protocol", stringValue(parameters.get("protocol"), "REST"));
        body.put(
            "externalId",
            stringValue(
                parameters.get("externalId"),
                stringValue(
                    parameters.get("sourceId"),
                    "sim-" + UUID.randomUUID().toString().substring(0, 8)
                )
            )
        );
        return body;
    }

    private Map<String, Object> simulatorConfigBody(
        Map<String, Object> parameters,
        Object dataSourceId,
        String sourceToken
    ) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("dataSourceId", dataSourceId);
        body.put(
            "name",
            stringValue(
                parameters.get("name"),
                stringValue(parameters.get("sourceId"), "simulator") + "-simulator"
            )
        );
        body.put("profile", stringValue(parameters.get("profile"), "FRIDGE"));
        body.put("protocol", stringValue(parameters.get("protocol"), "HTTP"));
        body.put(
            "yamlConfig",
            stringValue(
                parameters.get("yamlConfig"),
                fallbackYaml(
                    stringValue(parameters.get("sourceId"), "sim-fridge-001"),
                    stringValue(parameters.get("profile"), "FRIDGE")
                )
            )
        );
        putIfPresent(body, "sourceToken", sourceToken);
        return body;
    }

    private Map<String, Object> resultWith(
        String idKey,
        Object idValue,
        String objectKey,
        Object objectValue
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put(idKey, idValue);
        result.put(objectKey, objectValue);
        return result;
    }

    private void putIfPresent(Map<String, Object> body, String key, Object value) {
        if (value != null && !value.toString().isBlank()) {
            body.put(key, value);
        }
    }

    private String stringValue(Object value, String fallback) {
        return value == null || value.toString().isBlank() ? fallback : value.toString();
    }

    private Object firstNonNull(Object... values) {
        for (Object value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String fallbackYaml(String sourceId, String profile) {
        return """
        schemaVersion: 1
        simulator:
          name: %s-simulator
          profile: %s
          mode: NORMAL
          protocol: HTTP
        target:
          sourceId: "%s"
        schedule:
          interval: 5s
          startDelay: 0s
          duration: 30m
          speed: 1.0
        metrics:
          voltageV:
            type: constant
            value: 230.0
          activePowerW:
            type: cycle
            offValue:
              mean: 1.4
            onValue:
              mean: 120.0
              noise: 8.0
            cycle:
              onDuration:
                min: 8m
                max: 16m
              offDuration:
                min: 20m
                max: 45m
        anomalies: []
        """.formatted(sourceId, profile, sourceId);
    }
}

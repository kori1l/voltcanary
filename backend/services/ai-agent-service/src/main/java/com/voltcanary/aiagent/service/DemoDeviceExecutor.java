package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.domain.SimulatorProtocol;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.common.events.device.DataSourceProtocol;
import com.voltcanary.common.events.device.DataSourceType;
import com.voltcanary.common.web.Commercial;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/** Creates one temporary simulated device. Every step can be repeated under the original key. */
public final class DemoDeviceExecutor {

    private static final String AUTHORIZATION = "Authorization";
    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    private static final String USER = "X-User-Id";
    private static final String SOURCE_KEY_SUFFIX = "-source";
    private static final String SOURCE_PREFIX = "demo-";
    private static final String CONFIG_PATH = "/simulation/devices/{id}/config";

    private final RestClient devices;
    private final RestClient simulator;

    public DemoDeviceExecutor(RestClient devices, RestClient simulator) {
        this.devices = devices;
        this.simulator = simulator;
    }

    Map<String, Object> execute(AgentAction action, String authorization, UUID user, String key) {
        var parameters = action.parameters();
        var template = DemoTemplate.choose(parameters.get("profile"), parameters.get("type"));
        var device = createDevice(parameters, authorization, key);
        var deviceId = identity(device);
        var source = createSource(deviceId, authorization, key);
        var sourceId = identity(source);
        var externalId = String.valueOf(source.get("externalId"));
        if (!configured(deviceId, sourceId, authorization)) {
            configure(deviceId, sourceId, externalId, template, authorization, user);
        }
        var result = new LinkedHashMap<String, Object>();
        result.put("deviceId", deviceId);
        result.put("dataSourceId", sourceId);
        result.put("sourceExternalId", externalId);
        result.put("device", device);
        result.put("simulated", true);
        result.put("template", template.name());
        result.put("route", "/devices/" + deviceId + "?tab=telemetry");
        if (!Boolean.FALSE.equals(parameters.get("startImmediately"))) {
            result.put("simulationRun", start(deviceId, authorization, user));
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> createDevice(
        Map<String, Object> parameters,
        String authorization,
        String key
    ) {
        return devices
            .post()
            .uri("/devices")
            .header(Commercial.DEMO, Boolean.TRUE.toString())
            .header(AUTHORIZATION, authorization)
            .header(IDEMPOTENCY_KEY, key)
            .body(Map.of("name", parameters.get("name"), "type", parameters.get("type")))
            .retrieve()
            .body(Map.class);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> createSource(UUID device, String authorization, String key) {
        var name = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
        return devices
            .post()
            .uri("/devices/{id}/data-sources", device)
            .header(AUTHORIZATION, authorization)
            .header(IDEMPOTENCY_KEY, key + SOURCE_KEY_SUFFIX)
            .body(
                Map.of(
                    "sourceType",
                    DataSourceType.SIMULATOR,
                    "protocol",
                    DataSourceProtocol.REST,
                    "externalId",
                    SOURCE_PREFIX + name
                )
            )
            .retrieve()
            .body(Map.class);
    }

    private boolean configured(UUID device, UUID source, String authorization) {
        return read(CONFIG_PATH, device, authorization)
            .map(config -> source.toString().equals(String.valueOf(config.get("dataSourceId"))))
            .orElse(false);
    }

    @SuppressWarnings("unchecked")
    private Optional<Map<String, Object>> read(String path, UUID device, String authorization) {
        try {
            return Optional.ofNullable(
                simulator
                    .get()
                    .uri(path, device)
                    .header(AUTHORIZATION, authorization)
                    .retrieve()
                    .body(Map.class)
            );
        } catch (HttpClientErrorException.NotFound absent) {
            return Optional.empty();
        }
    }

    private void configure(
        UUID device,
        UUID source,
        String externalId,
        DemoTemplate template,
        String authorization,
        UUID user
    ) {
        Map<?, ?> issued = devices
            .post()
            .uri("/devices/{id}/data-sources/{source}/token", device, source)
            .header(AUTHORIZATION, authorization)
            .retrieve()
            .body(Map.class);
        Map<?, ?> prepared = simulator
            .get()
            .uri("/simulation/templates/{profile}?sourceId={source}", template, externalId)
            .header(AUTHORIZATION, authorization)
            .retrieve()
            .body(Map.class);
        if (
            issued == null ||
            issued.get("token") == null ||
            prepared == null ||
            prepared.get("yamlConfig") == null
        ) {
            throw new IllegalStateException("Incomplete demonstration setup");
        }
        simulator
            .put()
            .uri(CONFIG_PATH, device)
            .header(AUTHORIZATION, authorization)
            .header(USER, user.toString())
            .body(
                Map.of(
                    "dataSourceId",
                    source,
                    "name",
                    externalId,
                    "profile",
                    template,
                    "protocol",
                    SimulatorProtocol.HTTP,
                    "yamlConfig",
                    prepared.get("yamlConfig"),
                    "sourceToken",
                    issued.get("token")
                )
            )
            .retrieve()
            .toBodilessEntity();
    }

    /** A conflict means that this device is already running, which is the reviewed outcome. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> start(UUID device, String authorization, UUID user) {
        try {
            return simulator
                .post()
                .uri("/simulation/devices/{id}/start", device)
                .header(AUTHORIZATION, authorization)
                .header(USER, user.toString())
                .retrieve()
                .body(Map.class);
        } catch (HttpClientErrorException.Conflict running) {
            return read("/simulation/devices/{id}/status", device, authorization).orElseThrow(
                () -> running
            );
        }
    }

    private static UUID identity(Map<String, Object> created) {
        if (created == null || created.get("id") == null) {
            throw new IllegalStateException("Missing created identity");
        }
        return UUID.fromString(created.get("id").toString());
    }
}

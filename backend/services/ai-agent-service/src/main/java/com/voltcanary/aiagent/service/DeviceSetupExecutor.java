package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.config.AiAgentProperties;
import com.voltcanary.aiagent.domain.SourceSetupStatus;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.aiagent.port.DeviceIntegration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/** Owns device setup only; dashboard preparation/execution never enters this workflow. */
@Component
public class DeviceSetupExecutor {

    private static final String SOURCE_FIELD = "source";
    private static final String SOURCE_KEY_SUFFIX = "-source";
    private static final Set<Integer> SOURCE_REFUSALS = Set.of(
        HttpStatus.BAD_REQUEST.value(),
        HttpStatus.FORBIDDEN.value(),
        HttpStatus.CONFLICT.value()
    );

    private final RestClient devices;
    private final List<DeviceIntegration> integrations;
    private final AiAgentProperties properties;

    public DeviceSetupExecutor(
        RestClient.Builder builder,
        AiAgentProperties properties,
        List<DeviceIntegration> integrations
    ) {
        this.properties = properties;
        devices = builder.clone().baseUrl(properties.getServices().getDeviceBaseUrl()).build();
        this.integrations = List.copyOf(integrations);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> execute(AgentAction action, String authorization, String key) {
        var body = deviceBody(action);
        Map<String, Object> connection =
            action.parameters().get("connection") instanceof Map<?, ?> value
                ? (Map<String, Object>) value
                : Map.of();
        if (!connection.isEmpty()) {
            requireEnabled();
            if (
                !HslReviewTarget.PROVIDER.equals(connection.get("provider")) ||
                !DeviceIntegration.VEHICLE_TYPE.equals(body.get("type")) ||
                !List.of("bus", "tram").contains(connection.get("mode")) ||
                !String.valueOf(connection.get("vehicleKey")).matches("[0-9]{4}-[0-9]{5}")
            ) {
                throw new IllegalArgumentException("Unsupported reviewed integration");
            }
            // Fixed destination, no source mutation. Capacity/conflict validation precedes creation.
            integration(connection.get("provider").toString()).prepare(
                connection,
                authorization,
                key
            );
            body.put(
                "metadata",
                Map.of(
                    "setupMode",
                    "real",
                    "feedProvider",
                    "HSL",
                    "transportMode",
                    connection.get("mode"),
                    "externalVehicleId",
                    connection.get("vehicleKey"),
                    "city",
                    "Helsinki",
                    "attribution",
                    "HSL HFP open data"
                )
            );
        }
        Map<String, Object> device = devices
            .post()
            .uri("/devices")
            .header("Authorization", authorization)
            .header("Idempotency-Key", key)
            .body(body)
            .retrieve()
            .body(Map.class);
        if (device == null || device.get("id") == null) throw new IllegalStateException(
            "Missing created device identity"
        );
        var result = createdDevice(device);
        if (!connection.isEmpty()) {
            Map<String, Object> setup = integration(connection.get("provider").toString()).connect(
                device.get("id").toString(),
                connection,
                authorization,
                key
            );
            if (
                setup == null || !device.get("id").equals(setup.get("deviceId"))
            ) throw new IllegalStateException("Invalid setup receipt");
            result.putAll(setup);
            result.put("route", "/devices/" + device.get("id") + "?tab=movement");
        }
        connectSource(result, action, authorization, key);
        return result;
    }

    /** Owner receipt for an ordinary device. An empty result means no committed creation. */
    @SuppressWarnings("unchecked")
    public Optional<Map<String, Object>> receipt(
        AgentAction action,
        String authorization,
        String key
    ) {
        Map<String, Object> device;
        try {
            device = devices
                .post()
                .uri("/devices/creation-receipts/lookup")
                .header("Authorization", authorization)
                .header("Idempotency-Key", key)
                .body(deviceBody(action))
                .retrieve()
                .body(Map.class);
        } catch (HttpClientErrorException.Conflict definite) {
            throw definite;
        } catch (RestClientResponseException unreadable) {
            // A denied or failed read proves nothing about the original write.
            throw new IllegalStateException("Creation receipt is unavailable", unreadable);
        }
        if (device == null) return Optional.empty();
        if (device.get("id") == null) throw new IllegalStateException(
            "Missing created device identity"
        );
        var result = createdDevice(device);
        connectSource(result, action, authorization, key);
        return Optional.of(result);
    }

    /** Saves the reviewed source under its own stable key. The device stays valid if it is refused. */
    @SuppressWarnings("unchecked")
    private void connectSource(
        Map<String, Object> result,
        AgentAction action,
        String authorization,
        String key
    ) {
        if (!(action.parameters().get(SOURCE_FIELD) instanceof Map<?, ?> source)) return;
        Map<String, Object> saved;
        try {
            saved = devices
                .post()
                .uri("/devices/{id}/data-sources", result.get("deviceId"))
                .header("Authorization", authorization)
                .header("Idempotency-Key", key + SOURCE_KEY_SUFFIX)
                .body(source)
                .retrieve()
                .body(Map.class);
        } catch (RestClientResponseException refused) {
            if (!SOURCE_REFUSALS.contains(refused.getStatusCode().value())) throw refused;
            result.put("setupStatus", SourceSetupStatus.SOURCE_REJECTED.name());
            return;
        }
        if (saved == null || saved.get("id") == null) throw new IllegalStateException(
            "Missing created source identity"
        );
        result.put("dataSourceId", saved.get("id"));
        result.put("sourceExternalId", saved.get("externalId"));
        result.put(
            "setupStatus",
            SourceStatus.ACTIVE.name().equals(saved.get("status"))
                ? SourceSetupStatus.SOURCE_WAITING_FOR_READING.name()
                : SourceSetupStatus.SOURCE_SETTINGS_REQUIRED.name()
        );
    }

    private static Map<String, Object> deviceBody(AgentAction action) {
        var body = new LinkedHashMap<String, Object>();
        for (String field : List.of("name", "type", "locationId", "manufacturer", "model")) {
            if (action.parameters().get(field) != null) body.put(
                field,
                action.parameters().get(field)
            );
        }
        return body;
    }

    private static Map<String, Object> createdDevice(Map<String, Object> device) {
        var result = new LinkedHashMap<String, Object>();
        result.put("deviceId", device.get("id"));
        result.put("device", device);
        result.put("route", "/devices/" + device.get("id") + "?tab=configuration");
        result.put("setupStatus", SourceSetupStatus.SOURCE_NOT_CONNECTED.name());
        return result;
    }

    public Map<?, ?> status(UUID deviceId, String authorization) {
        requireEnabled();
        return integration(HslReviewTarget.PROVIDER).status(deviceId.toString(), authorization);
    }

    /** Separate source step for new v2 plans; legacy composite device commands retain execute(). */
    public Map<String, Object> connectExisting(
        AgentAction action,
        String authorization,
        String key
    ) {
        requireEnabled();
        var values = action.parameters();
        if (
            !HslReviewTarget.PROVIDER.equals(values.get("provider"))
        ) throw new IllegalArgumentException("Integration is not installed");
        String deviceId = UUID.fromString(String.valueOf(values.get("deviceId"))).toString();
        var intent = Map.<String, Object>of(
            "provider",
            HslReviewTarget.PROVIDER,
            "mode",
            values.get("mode"),
            "vehicleKey",
            values.get("vehicleKey")
        );
        var adapter = integration(HslReviewTarget.PROVIDER);
        adapter.prepare(intent, authorization, key);
        var receipt = adapter.connect(deviceId, intent, authorization, key);
        if (
            receipt == null ||
            !deviceId.equals(String.valueOf(receipt.get("deviceId"))) ||
            receipt.get("dataSourceId") == null
        ) throw new IllegalStateException("Invalid source receipt");
        var result = new LinkedHashMap<>(receipt);
        result.put("route", "/devices/" + deviceId + "?tab=movement");
        return result;
    }

    private DeviceIntegration integration(String provider) {
        return integrations
            .stream()
            .filter(value -> value.provider().equals(provider))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Integration is not installed"));
    }

    private void requireEnabled() {
        if (!properties.isDeviceSetupEnabled()) throw new IllegalArgumentException(
            "Device integration setup is disabled"
        );
    }
}

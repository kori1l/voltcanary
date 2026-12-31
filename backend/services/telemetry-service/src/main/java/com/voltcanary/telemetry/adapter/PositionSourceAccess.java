package com.voltcanary.telemetry.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.VehiclePositionTargets;
import com.voltcanary.telemetry.config.TelemetryAuthorizationProperties;
import com.voltcanary.telemetry.domain.PositionReadPolicy;
import com.voltcanary.telemetry.domain.PositionTarget;
import com.voltcanary.telemetry.domain.TelemetryFailure;
import com.voltcanary.telemetry.service.PositionSources;
import java.net.http.HttpClient;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class PositionSourceAccess implements PositionSources {

    private record SourceTargets(List<PositionTarget> targets) {}

    private record FoundSource(UUID deviceId, JsonNode source) {}

    private final RestClient client;
    private final String token;

    public PositionSourceAccess(
        TelemetryAuthorizationProperties properties,
        RestClient.Builder builder
    ) {
        var factory = new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(properties.getTimeout()).build()
        );
        factory.setReadTimeout(properties.getTimeout());
        client = builder
            .baseUrl(properties.getDeviceServiceBaseUrl())
            .requestFactory(factory)
            .build();
        token = properties.getInternalServiceToken();
    }

    @Override
    public void requireFleet(String user, List<VehiclePositionTargets.Target> targets) {
        if (user == null || user.isBlank()) {
            throw new ApplicationFailure(
                TelemetryFailure.USER_REQUIRED,
                "Missing authenticated user"
            );
        }
        final UUID userId;
        try {
            userId = UUID.fromString(user);
        } catch (IllegalArgumentException invalid) {
            throw new ApplicationFailure(
                TelemetryFailure.USER_INVALID,
                "Invalid authenticated user"
            );
        }
        try {
            JsonNode response = client
                .post()
                .uri("/internal/vehicles/position-sources")
                .header("X-Internal-Service-Token", token)
                .body(new VehiclePositionTargets(userId, targets))
                .retrieve()
                .onStatus(HttpStatusCode::is4xxClientError, (request, result) -> {
                    throw new ApplicationFailure(
                        TelemetryFailure.FLEET_BINDING_DENIED,
                        "Fleet binding access denied"
                    );
                })
                .body(JsonNode.class);
            if (response == null || !response.path("allowed").asBoolean()) {
                throw new ApplicationFailure(
                    TelemetryFailure.FLEET_BINDING_DENIED,
                    "Fleet binding access denied"
                );
            }
        } catch (ApplicationFailure exception) {
            throw exception;
        } catch (RestClientException | IllegalStateException exception) {
            throw new ApplicationFailure(
                TelemetryFailure.FLEET_AUTHORIZATION_UNAVAILABLE,
                "Fleet authorization unavailable",
                exception
            );
        }
    }

    @Override
    public void require(UUID device, String source) {
        requireIdentifier(source);
        try {
            JsonNode response = client
                .get()
                .uri(builder ->
                    builder
                        .path("/internal/devices/{id}/position-source")
                        .queryParam("sourceId", "{sourceId}")
                        .build(device, source)
                )
                .header("X-Internal-Service-Token", token)
                .retrieve()
                .onStatus(HttpStatusCode::is4xxClientError, (request, result) -> {
                    throw foreignSource();
                })
                .body(JsonNode.class);
            if (response == null || !confirms(response, device, source)) {
                throw foreignSource();
            }
        } catch (ApplicationFailure exception) {
            throw exception;
        } catch (RestClientException | IllegalStateException exception) {
            throw unavailable(exception);
        }
    }

    @Override
    public void requireAll(Map<UUID, String> sources) {
        sources.values().forEach(PositionSourceAccess::requireIdentifier);
        try {
            FoundSource[] found = client
                .post()
                .uri("/internal/devices/position-sources")
                .header("X-Internal-Service-Token", token)
                .body(
                    new SourceTargets(
                        sources
                            .entrySet()
                            .stream()
                            .map(entry -> new PositionTarget(entry.getKey(), entry.getValue()))
                            .toList()
                    )
                )
                .retrieve()
                .onStatus(HttpStatusCode::is4xxClientError, (request, result) -> {
                    throw foreignSource();
                })
                .body(FoundSource[].class);
            // The device service leaves out every target that does not belong to its device.
            Set<UUID> confirmed = Arrays.stream(found == null ? new FoundSource[0] : found)
                .filter(
                    item ->
                        item.source() != null &&
                        sources.containsKey(item.deviceId()) &&
                        confirms(item.source(), item.deviceId(), sources.get(item.deviceId()))
                )
                .map(FoundSource::deviceId)
                .collect(Collectors.toSet());
            if (!confirmed.equals(sources.keySet())) {
                throw foreignSource();
            }
        } catch (ApplicationFailure exception) {
            throw exception;
        } catch (RestClientException | IllegalStateException exception) {
            throw unavailable(exception);
        }
    }

    private static boolean confirms(JsonNode response, UUID device, String source) {
        return (
            device.toString().equals(response.path("deviceId").asText()) &&
            source.equals(response.path("sourceId").asText())
        );
    }

    private static void requireIdentifier(String source) {
        if (
            source == null ||
            source.isBlank() ||
            source.length() > PositionReadPolicy.MAX_SOURCE_ID_LENGTH
        ) {
            throw new ApplicationFailure(
                TelemetryFailure.POSITION_SOURCE_REQUIRED,
                "sourceId is required"
            );
        }
    }

    private static ApplicationFailure foreignSource() {
        return new ApplicationFailure(
            TelemetryFailure.POSITION_SOURCE_FOREIGN,
            "Source does not belong to device"
        );
    }

    private static ApplicationFailure unavailable(RuntimeException cause) {
        return new ApplicationFailure(
            TelemetryFailure.POSITION_SOURCE_AUTHORIZATION_UNAVAILABLE,
            "Source authorization unavailable",
            cause
        );
    }
}

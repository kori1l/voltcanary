package com.voltcanary.telemetry.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.VehiclePositionTargets;
import com.voltcanary.telemetry.config.TelemetryAuthorizationProperties;
import com.voltcanary.telemetry.domain.PositionReadPolicy;
import com.voltcanary.telemetry.domain.TelemetryFailure;
import com.voltcanary.telemetry.service.PositionSources;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class PositionSourceAccess implements PositionSources {

    private final RestClient client;
    private final String token;

    public PositionSourceAccess(
        TelemetryAuthorizationProperties properties,
        RestClient.Builder builder
    ) {
        var factory = new JdkClientHttpRequestFactory(
            java.net.http.HttpClient.newBuilder().connectTimeout(properties.getTimeout()).build()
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
        if (user == null || user.isBlank()) throw new ApplicationFailure(
            TelemetryFailure.USER_REQUIRED,
            "Missing authenticated user"
        );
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
            if (
                response == null || !response.path("allowed").asBoolean()
            ) throw new ApplicationFailure(
                TelemetryFailure.FLEET_BINDING_DENIED,
                "Fleet binding access denied"
            );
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
                    throw new ApplicationFailure(
                        TelemetryFailure.POSITION_SOURCE_FOREIGN,
                        "Source does not belong to device"
                    );
                })
                .body(JsonNode.class);
            if (
                response == null ||
                !device.toString().equals(response.path("deviceId").asText()) ||
                !source.equals(response.path("sourceId").asText())
            ) {
                throw new ApplicationFailure(
                    TelemetryFailure.POSITION_SOURCE_FOREIGN,
                    "Source does not belong to device"
                );
            }
        } catch (ApplicationFailure exception) {
            throw exception;
        } catch (RestClientException | IllegalStateException exception) {
            throw new ApplicationFailure(
                TelemetryFailure.POSITION_SOURCE_AUTHORIZATION_UNAVAILABLE,
                "Source authorization unavailable",
                exception
            );
        }
    }
}

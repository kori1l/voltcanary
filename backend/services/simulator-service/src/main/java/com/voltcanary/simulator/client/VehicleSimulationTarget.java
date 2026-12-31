package com.voltcanary.simulator.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.simulator.config.SimulationTargetProperties;
import com.voltcanary.simulator.domain.SimulationFailure;
import com.voltcanary.simulator.domain.SimulationProfile;
import com.voltcanary.simulator.yaml.SimulationConfigModel;
import java.util.UUID;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class VehicleSimulationTarget {

    /** Values of the device service, which owns these types. */
    private static final String VEHICLE_DEVICE_TYPE = "VEHICLE";
    private static final String SIMULATED_SOURCE_TYPE = "SIMULATOR";
    private static final String REST_SOURCE_PROTOCOL = "REST";

    private final RestClient client;
    private final String token;

    public VehicleSimulationTarget(
        SimulationTargetProperties properties,
        RestClient.Builder builder
    ) {
        client = builder.baseUrl(properties.getDeviceServiceBaseUrl()).build();
        token = properties.getInternalServiceToken();
    }

    private record Owner(UUID deviceId, UUID accountId) {}

    public UUID account(UUID deviceId) {
        try {
            var owner = client
                .get()
                .uri("/internal/devices/{id}/owner", deviceId)
                .header("X-Internal-Service-Token", token)
                .retrieve()
                .body(Owner.class);
            if (owner != null && deviceId.equals(owner.deviceId()) && owner.accountId() != null) {
                return owner.accountId();
            }
        } catch (RestClientException failure) {
            throw new ApplicationFailure(
                SimulationFailure.DEVICE_AUTHORITY_UNAVAILABLE,
                "Device owner unavailable",
                failure
            );
        }
        throw new ApplicationFailure(
            SimulationFailure.DEVICE_AUTHORITY_UNAVAILABLE,
            "Device owner unavailable"
        );
    }

    public void require(
        UUID userId,
        UUID deviceId,
        UUID dataSourceId,
        SimulationConfigModel model
    ) {
        if (model.profile() != SimulationProfile.VEHICLE_GPS) {
            return;
        }
        try {
            JsonNode access = client
                .get()
                .uri("/internal/devices/{id}/access?userId={user}", deviceId, userId)
                .header("X-Internal-Service-Token", token)
                .retrieve()
                .body(JsonNode.class);
            if (access == null || !access.path("allowed").asBoolean()) {
                throw new ApplicationFailure(
                    SimulationFailure.VEHICLE_ACCESS_DENIED,
                    "Vehicle access denied"
                );
            }
            JsonNode source = client
                .get()
                .uri(builder ->
                    builder
                        .path("/internal/devices/{id}/position-source")
                        .queryParam("sourceId", model.sourceId())
                        .build(deviceId)
                )
                .header("X-Internal-Service-Token", token)
                .retrieve()
                .onStatus(HttpStatusCode::is4xxClientError, (request, response) -> {
                    throw new ApplicationFailure(
                        SimulationFailure.VEHICLE_SOURCE_INVALID,
                        "Vehicle source unavailable"
                    );
                })
                .body(JsonNode.class);
            if (
                source == null ||
                !VEHICLE_DEVICE_TYPE.equals(source.path("deviceType").asText()) ||
                !SIMULATED_SOURCE_TYPE.equals(source.path("sourceType").asText()) ||
                !REST_SOURCE_PROTOCOL.equals(source.path("protocol").asText()) ||
                !dataSourceId.toString().equals(source.path("dataSourceId").asText())
            ) {
                throw new ApplicationFailure(
                    SimulationFailure.VEHICLE_SOURCE_INVALID,
                    "VEHICLE_GPS requires a vehicle SIMULATOR/REST source"
                );
            }
        } catch (RestClientException exception) {
            throw new ApplicationFailure(
                SimulationFailure.DEVICE_AUTHORITY_UNAVAILABLE,
                "Vehicle source authorization unavailable",
                exception
            );
        }
    }
}

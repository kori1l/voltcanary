package com.voltcanary.telemetry.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.telemetry.config.TelemetryAuthorizationProperties;
import com.voltcanary.telemetry.domain.TelemetryFailure;
import com.voltcanary.telemetry.service.VariableSources;
import com.voltcanary.telemetry.variable.domain.VariableSeriesData.Descriptor;
import java.net.http.HttpClient;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class VariableSourceAccess implements VariableSources {

    private static final int MAX_CAPABILITY_TARGETS = 500;

    private record CapabilityRequest(UUID deviceId, List<ActiveVariable> targets) {}

    private final RestClient client;
    private final String token;

    public VariableSourceAccess(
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
    public void require(UUID device, UUID source) {
        try {
            JsonNode result = client
                .get()
                .uri("/internal/data-sources/{id}", source)
                .header("X-Internal-Service-Token", token)
                .retrieve()
                .onStatus(HttpStatusCode::is4xxClientError, (request, response) -> {
                    throw new ApplicationFailure(
                        TelemetryFailure.VARIABLE_SOURCE_DENIED,
                        "Variable source access denied"
                    );
                })
                .body(JsonNode.class);
            if (result == null || !device.toString().equals(result.path("deviceId").asText())) {
                throw new ApplicationFailure(
                    TelemetryFailure.VARIABLE_SOURCE_DENIED,
                    "Variable source access denied"
                );
            }
        } catch (ApplicationFailure failure) {
            throw failure;
        } catch (RestClientException failure) {
            throw new ApplicationFailure(
                TelemetryFailure.VARIABLE_SOURCE_AUTHORIZATION_UNAVAILABLE,
                "Variable source authorization unavailable",
                failure
            );
        }
    }

    @Override
    public Set<ActiveVariable> active(UUID device, List<Descriptor> descriptors) {
        if (descriptors.isEmpty()) {
            return Set.of();
        }
        if (descriptors.size() > MAX_CAPABILITY_TARGETS) {
            throw new ApplicationFailure(
                TelemetryFailure.VARIABLE_CATALOGUE_TOO_LARGE,
                "Variable catalogue exceeds batch budget"
            );
        }
        var targets = descriptors
            .stream()
            .map(item -> new ActiveVariable(item.dataSourceId(), item.variableId()))
            .toList();
        try {
            ActiveVariable[] active = client
                .post()
                .uri("/internal/device-variable-runtime-access")
                .header("X-Internal-Service-Token", token)
                .body(new CapabilityRequest(device, targets))
                .retrieve()
                .body(ActiveVariable[].class);
            if (active == null) {
                throw new IllegalStateException("Missing capabilities");
            }
            return Set.copyOf(Arrays.asList(active));
        } catch (RestClientException | IllegalStateException failure) {
            throw new ApplicationFailure(
                TelemetryFailure.VARIABLE_CAPABILITIES_UNAVAILABLE,
                "Current variable capabilities unavailable",
                failure
            );
        }
    }
}

package com.voltcanary.dashboard.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.events.telemetry.TelemetryFieldType;
import com.voltcanary.common.web.JacksonRestClients;
import com.voltcanary.dashboard.config.DashboardReadProperties;
import com.voltcanary.dashboard.domain.CapabilitySourceFreshness;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.DeviceTypeCodes;
import com.voltcanary.dashboard.domain.VehicleFieldValueType;
import com.voltcanary.dashboard.port.DashboardCapabilityEvidence;
import com.voltcanary.dashboard.port.TemplateDeviceCatalogue;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Component
public class HttpDashboardCapabilityEvidence implements DashboardCapabilityEvidence {

    private static final int MAX_RECORDED_FIELD_METADATA = 400;
    private static final int MAX_FIELD_KEY_CHARACTERS = 100;
    private static final Pattern FIELD_KEY = Pattern.compile(
        "[A-Za-z][A-Za-z0-9_.]{0," + (MAX_FIELD_KEY_CHARACTERS - 1) + "}"
    );

    private final TemplateDeviceCatalogue catalogue;
    private final RestClient telemetry;

    public HttpDashboardCapabilityEvidence(
        TemplateDeviceCatalogue catalogue,
        DashboardReadProperties properties
    ) {
        this.catalogue = catalogue;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.timeout());
        factory.setReadTimeout(properties.timeout());
        telemetry = JacksonRestClients.builder()
            .baseUrl(properties.telemetryBaseUrl().toString())
            .requestFactory(factory)
            .build();
    }

    @Override
    public Device read(String authorization, UUID deviceId) {
        var device = catalogue.read(authorization, deviceId);
        JsonNode response = get("/telemetry/devices/" + deviceId + "/fields", authorization);
        if (response == null || !response.isArray()) {
            throw new DashboardFailure(
                DashboardFailureCode.INVALID_READ_RESPONSE,
                "Recorded field metadata is unavailable"
            );
        }
        if (response.size() > MAX_RECORDED_FIELD_METADATA) {
            throw new DashboardFailure(
                DashboardFailureCode.LIMIT_EXCEEDED,
                "Narrow the device/source selection; recorded field metadata exceeds limits"
            );
        }
        var fields = new ArrayList<Field>();
        for (JsonNode field : response) {
            if (
                !field.path("key").isTextual() ||
                !FIELD_KEY.matcher(field.path("key").asText()).matches()
            ) {
                throw new DashboardFailure(
                    DashboardFailureCode.INVALID_READ_RESPONSE,
                    "Recorded field metadata is invalid"
                );
            }
            try {
                fields.add(
                    new Field(
                        field.path("key").asText(),
                        field.path("label").asText(),
                        vehicleFieldType(field.path("type")),
                        field.path("unit").asText(),
                        field.path("sourceId").asText(),
                        field.hasNonNull("value"),
                        field.hasNonNull("recordedAt")
                            ? Instant.parse(field.path("recordedAt").asText())
                            : null
                    )
                );
            } catch (DateTimeParseException invalid) {
                throw new DashboardFailure(
                    DashboardFailureCode.INVALID_READ_RESPONSE,
                    "Recorded field timestamp is invalid"
                );
            }
        }
        var sources = new ArrayList<Source>();
        for (var source : device.sources()) {
            if (source.sourceId() == null || source.sourceId().isBlank()) {
                throw new DashboardFailure(
                    DashboardFailureCode.INVALID_READ_RESPONSE,
                    "Recorded source identity is unavailable"
                );
            }
            CapabilitySourceFreshness freshness = CapabilitySourceFreshness.UNKNOWN;
            if (device.type().equals(DeviceTypeCodes.VEHICLE)) {
                JsonNode latest = get(
                    "/telemetry/devices/" + deviceId + "/positions/latest?sourceId={source}",
                    authorization,
                    source.sourceId()
                );
                if (latest == null) {
                    throw new DashboardFailure(
                        DashboardFailureCode.INVALID_READ_RESPONSE,
                        "Source availability response is unavailable"
                    );
                }
                freshness = sourceFreshness(latest);
            }
            sources.add(new Source(source.id(), source.sourceId(), freshness));
        }
        return new Device(
            device.id(),
            device.name(),
            device.type(),
            device.metrics(),
            List.copyOf(sources),
            List.copyOf(fields)
        );
    }

    private VehicleFieldValueType vehicleFieldType(JsonNode value) {
        if (value.isTextual()) {
            try {
                return VehicleFieldValueType.fromTelemetry(
                    TelemetryFieldType.fromWire(value.textValue())
                );
            } catch (IllegalArgumentException invalid) {
                throw new DashboardFailure(
                    DashboardFailureCode.INVALID_READ_RESPONSE,
                    "Recorded field type is unsupported"
                );
            }
        }
        throw new DashboardFailure(
            DashboardFailureCode.INVALID_READ_RESPONSE,
            "Recorded field type must be textual"
        );
    }

    private CapabilitySourceFreshness sourceFreshness(JsonNode latest) {
        if (!latest.isObject()) {
            throw invalidFreshness();
        }
        JsonNode value = latest.get("freshness");
        if (value == null || value.isNull()) {
            return CapabilitySourceFreshness.UNKNOWN;
        }
        if (value.isTextual()) {
            try {
                return CapabilitySourceFreshness.fromWire(value.textValue());
            } catch (IllegalArgumentException invalid) {
                throw invalidFreshness();
            }
        }
        throw invalidFreshness();
    }

    private DashboardFailure invalidFreshness() {
        return new DashboardFailure(
            DashboardFailureCode.INVALID_READ_RESPONSE,
            "Source availability response is invalid"
        );
    }

    private JsonNode get(String path, String authorization, Object... variables) {
        try {
            return telemetry
                .get()
                .uri(path, variables)
                .header("Authorization", authorization)
                .retrieve()
                .body(JsonNode.class);
        } catch (RestClientResponseException failure) {
            if (
                failure.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND) ||
                failure.getStatusCode().isSameCodeAs(HttpStatus.FORBIDDEN)
            ) {
                throw new DashboardFailure(
                    DashboardFailureCode.NOT_FOUND,
                    "Selected capability evidence is unavailable"
                );
            }
            throw new DashboardFailure(
                DashboardFailureCode.DEPENDENCY_UNAVAILABLE,
                "Capability evidence could not be read"
            );
        } catch (RestClientException failure) {
            throw new DashboardFailure(
                DashboardFailureCode.DEPENDENCY_UNAVAILABLE,
                "Capability evidence could not be read"
            );
        }
    }
}

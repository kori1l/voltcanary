package com.voltcanary.device.variable.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.events.telemetry.TelemetryFieldPolicy;
import com.voltcanary.common.events.telemetry.TelemetryFieldType;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.variable.port.VariableRetentionReads;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class VariableRetentionGuard {

    private final VariableRetentionReads reads;
    private final ObjectMapper mapper;

    public void check(UUID sourceId, Map<String, Object> mapping) {
        if (sourceId == null) {
            return;
        }
        var snapshot = reads.lockAndRead(sourceId);
        if (snapshot.inputPaths().isEmpty()) {
            return;
        }
        TelemetryFieldPolicy policy = policy(mapping);
        TelemetryFieldPolicy current = policy(snapshot.currentMapping());
        for (var paths : snapshot.inputPaths()) {
            for (String path : paths.values()) {
                if (!retained(policy, path)) {
                    throw DeviceFailure.VARIABLE_INPUT_NOT_RETAINED.because(
                        "Input " + path + " is required by an enabled variable"
                    );
                }
                if (current != null) {
                    var before = current
                        .fields()
                        .stream()
                        .filter(field -> field.path().equals(path))
                        .findFirst()
                        .orElseThrow();
                    var after =
                        policy == null
                            ? null
                            : policy
                                  .fields()
                                  .stream()
                                  .filter(field -> field.path().equals(path))
                                  .findFirst()
                                  .orElse(null);
                    if (
                        after == null ||
                        !Objects.equals(before.key(), after.key()) ||
                        !Objects.equals(before.unit(), after.unit())
                    ) {
                        throw DeviceFailure.VARIABLE_INPUT_IN_USE.because(
                            "Disable dependent variables before changing input identity or unit"
                        );
                    }
                }
            }
        }
    }

    public TelemetryFieldPolicy policy(Map<String, Object> mapping) {
        if (mapping == null || !mapping.containsKey(TelemetryFieldPolicy.CONFIGURATION_KEY)) {
            return null;
        }
        return mapper.convertValue(
            mapping.get(TelemetryFieldPolicy.CONFIGURATION_KEY),
            TelemetryFieldPolicy.class
        );
    }

    public boolean retained(TelemetryFieldPolicy policy, String path) {
        if (policy == null) {
            return List.of(
                "temperatureC",
                "voltageV",
                "currentA",
                "activePowerW",
                "energyWh",
                "rssi",
                "vibrationMmS",
                "runtimeHours",
                "powerFactor",
                "frequencyHz",
                "latitude",
                "longitude",
                "speedKmh",
                "headingDeg",
                "fuelPercent",
                "odometerKm",
                "ignition"
            ).contains(path);
        }
        return policy
            .fields()
            .stream()
            .anyMatch(
                field ->
                    field.path().equals(path) &&
                    field.store() &&
                    field.type() == TelemetryFieldType.NUMBER
            );
    }
}

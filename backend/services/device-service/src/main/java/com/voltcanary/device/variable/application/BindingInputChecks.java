package com.voltcanary.device.variable.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.events.telemetry.TelemetryFieldPolicy;
import com.voltcanary.common.events.telemetry.VariableContract;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.domain.InvalidRequestException;
import com.voltcanary.device.domain.SourceRuntimeJson;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.settings.VariableDefinitionProperties;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Checks that a source keeps the inputs that a variable binding reads. */
@Component
@RequiredArgsConstructor
class BindingInputChecks {

    private static final Pattern INPUT_PATH = Pattern.compile(
        "[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*){0,3}"
    );

    private final VariableRetentionGuard retention;
    private final ObjectMapper mapper;
    private final VariableDefinitionProperties properties;

    void requireProcessing() {
        if (!properties.isActivationEnabled()) {
            throw DeviceFailure.VARIABLE_PROCESSING_DISABLED.because(
                "Variable processing is not enabled for activation"
            );
        }
    }

    void requireRetained(String mapping, VariableContract contract, VariableBindings.Edit edit) {
        if (!contract.inputs().keySet().equals(edit.inputPaths().keySet())) {
            throw new InvalidRequestException(DeviceMessages.INPUT_ALIASES_DO_NOT_MATCH_REVISION);
        }
        var policy = retention.policy(SourceRuntimeJson.objectMap(mapper, mapping));
        for (var entry : edit.inputPaths().entrySet()) {
            if (entry.getValue() == null || !INPUT_PATH.matcher(entry.getValue()).matches()) {
                throw new InvalidRequestException(DeviceMessages.INPUT_PATH_INVALID);
            }
            if (edit.enabled() && !retention.retained(policy, entry.getValue())) {
                throw DeviceFailure.VARIABLE_INPUT_NOT_RETAINED.because(
                    "Retain numeric input " + entry.getValue() + " before activation"
                );
            }
            if (edit.enabled() && policy != null) {
                requireUnit(
                    policy,
                    entry.getValue(),
                    contract.inputs().get(entry.getKey()).unit().symbol()
                );
            }
        }
    }

    private static void requireUnit(TelemetryFieldPolicy policy, String path, String unit) {
        boolean compatible = policy
            .fields()
            .stream()
            .anyMatch(field -> field.path().equals(path) && field.unit().equals(unit));
        if (!compatible) {
            throw new InvalidRequestException(DeviceMessages.INPUT_UNIT_DIFFERS_FROM_FIELD);
        }
    }
}

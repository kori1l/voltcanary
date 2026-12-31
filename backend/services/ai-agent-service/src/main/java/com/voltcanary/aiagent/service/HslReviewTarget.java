package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.port.DeviceIntegration;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/** Connection identity proposed by the model and checked by the owner service. */
record HslReviewTarget(Mode mode, String vehicleKey) {
    static final String CREATE_MODE_FIELD = "hslMode";
    static final String CREATE_KEY_FIELD = "hslVehicleKey";
    static final String SOURCE_MODE_FIELD = "mode";
    static final String SOURCE_KEY_FIELD = "vehicleKey";
    static final String PROVIDER_FIELD = "provider";
    static final String PROVIDER = DeviceIntegration.HSL_PROVIDER;
    static final String VEHICLE_KEY_PATTERN = "^[0-9]{4}-[0-9]{5}$";
    private static final Pattern VALID_KEY = Pattern.compile(VEHICLE_KEY_PATTERN);

    enum Mode {
        BUS,
        TRAM;

        String wireValue() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    static Optional<HslReviewTarget> from(
        Map<String, Object> values,
        String modeField,
        String keyField
    ) {
        if (
            !(values.get(modeField) instanceof String mode) ||
            !(values.get(keyField) instanceof String key) ||
            !VALID_KEY.matcher(key).matches()
        ) {
            return Optional.empty();
        }
        for (var value : Mode.values()) {
            if (value.wireValue().equals(mode)) {
                return Optional.of(new HslReviewTarget(value, key));
            }
        }
        return Optional.empty();
    }

    boolean suppliedIn(String text) {
        return Pattern.compile("(?<![0-9])" + Pattern.quote(vehicleKey) + "(?![0-9])")
            .matcher(text)
            .find();
    }

    Map<String, Object> ownerLookup() {
        return Map.of(
            "protocol",
            "REST",
            "adapterConfig",
            Map.of(
                PROVIDER_FIELD,
                PROVIDER,
                "transportMode",
                mode.wireValue(),
                "externalVehicleId",
                vehicleKey
            )
        );
    }
}

package com.voltcanary.aiagent.service;

import java.util.Arrays;
import java.util.Optional;

/** Simulator profiles that produce appliance readings for a demonstration. */
public enum DemoTemplate {
    FRIDGE,
    AIR_CONDITIONER,
    BOILER,
    PUMP,
    HEATER,
    GENERIC_APPLIANCE;

    static Optional<DemoTemplate> named(Object value) {
        return Arrays.stream(values())
            .filter(template -> template.name().equals(value))
            .findFirst();
    }

    /** An explicit unknown template is rejected; an omitted one follows the device type. */
    static DemoTemplate choose(Object requested, Object deviceType) {
        if (requested != null && !requested.toString().isBlank()) {
            return named(requested).orElseThrow(() ->
                new IllegalArgumentException("Unknown demonstration template")
            );
        }
        return named(deviceType).orElse(GENERIC_APPLIANCE);
    }
}

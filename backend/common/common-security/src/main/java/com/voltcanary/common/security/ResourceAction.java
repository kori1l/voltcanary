package com.voltcanary.common.security;

import java.util.Arrays;

/** Explicit workspace resource capabilities; independent of membership and platform roles. */
public enum ResourceAction {
    DEVICE_READ("device.read"),
    TELEMETRY_READ("telemetry.read"),
    ANALYTICS_READ("analytics.read"),
    INCIDENT_READ("incident.read"),
    INCIDENT_ACK("incident.ack"),
    INCIDENT_RESOLVE("incident.resolve"),
    MAINTENANCE_READ("maintenance.read"),
    MAINTENANCE_WRITE("maintenance.write"),
    ML_READ("ml.read"),
    ML_WRITE("ml.write"),
    TARIFF_READ("tariff.read"),
    TARIFF_WRITE("tariff.write"),
    OPERATIONAL_READ("operational.read"),
    OPERATIONAL_WRITE("operational.write");

    private final String wireValue;

    ResourceAction(String wireValue) {
        this.wireValue = wireValue;
    }

    public String wireValue() {
        return wireValue;
    }

    public static ResourceAction fromWire(String value) {
        return Arrays.stream(values())
            .filter(action -> action.wireValue.equals(value))
            .findFirst()
            .orElseThrow(() ->
                new IllegalArgumentException("Unsupported resource action: " + value)
            );
    }
}

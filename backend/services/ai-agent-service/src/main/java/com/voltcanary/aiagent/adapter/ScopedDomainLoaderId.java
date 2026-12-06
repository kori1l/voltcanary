package com.voltcanary.aiagent.adapter;

/** Registered domain loaders; wire identifiers are used only at the contract boundary. */
public enum ScopedDomainLoaderId {
    DEVICE_CATALOGUE("device.catalogue"),
    DEVICE_TYPES("device.types"),
    LOCATION_CATALOGUE("location.catalogue"),
    DEVICE_READ("device.read"),
    SOURCE_LIST("source.list"),
    DASHBOARD_READ("dashboard.read"),
    DASHBOARD_WIDGET_TYPES("dashboard.widgetTypes"),
    DASHBOARD_CAPABILITIES("dashboard.capabilities");

    private final String wireValue;

    ScopedDomainLoaderId(String wireValue) {
        this.wireValue = wireValue;
    }

    public String wireValue() {
        return wireValue;
    }

    public boolean readsSingleResource() {
        return this == DEVICE_READ || this == DASHBOARD_READ;
    }
}

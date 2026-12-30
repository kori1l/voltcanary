package com.voltcanary.common.events.device;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum DataSourceType {
    SMART_PLUG,
    SENSOR,
    SIMULATOR,
    HOME_ASSISTANT,
    CSV,
    MQTT,
    API,
    SHELLY,
    TASMOTA,
    TUYA,
    CUSTOM;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static DataSourceType fromWire(String value) {
        return valueOf(value);
    }
}

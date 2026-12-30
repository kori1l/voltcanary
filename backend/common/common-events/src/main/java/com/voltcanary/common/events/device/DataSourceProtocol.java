package com.voltcanary.common.events.device;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum DataSourceProtocol {
    REST,
    MQTT,
    CSV,
    HTTP_POLLING,
    MODBUS_TCP,
    OPC_UA,
    WEBHOOK,
    HOME_ASSISTANT,
    VENDOR_API;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static DataSourceProtocol fromWire(String value) {
        return valueOf(value);
    }
}

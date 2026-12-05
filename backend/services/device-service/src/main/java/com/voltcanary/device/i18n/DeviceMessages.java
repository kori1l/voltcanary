package com.voltcanary.device.i18n;

import com.voltcanary.common.web.LocalizedMessages;

public enum DeviceMessages {
    FLEET_REQUIRES_A_USER_AND_1_100_TARGETS,
    NATIVE_IMPORT_REQUIRES_BUSINESS_KEYS,
    NATIVE_HISTORY_UNAVAILABLE,
    NATIVE_TEMPORAL_QUERY_REQUIRES_INTERVAL;

    public String text() {
        return LocalizedMessages.text("device-messages", name());
    }
}

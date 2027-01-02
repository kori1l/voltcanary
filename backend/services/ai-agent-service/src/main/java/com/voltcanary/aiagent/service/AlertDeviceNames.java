package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.i18n.AlertMessages;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Current device names for one answer. A device that cannot be read keeps its alert visible. */
@RequiredArgsConstructor
final class AlertDeviceNames {

    private final PrimaryDeviceReads devices;
    private final String authorization;
    private final Map<UUID, String> known = new HashMap<>();

    String name(UUID device) {
        return known.computeIfAbsent(device, this::read);
    }

    private String read(UUID device) {
        try {
            String name = devices.device(device, authorization).path("name").asText().strip();
            if (!name.isEmpty()) {
                return name;
            }
        } catch (ApplicationFailure unavailable) {
            // The alert itself was authorized by its owner; only the label is missing.
        }
        return AlertMessages.ALERT_DEVICE_UNAVAILABLE.text();
    }
}

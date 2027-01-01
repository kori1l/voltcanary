package com.voltcanary.device.dto;

import java.util.UUID;

public record SourceConnectionMatch(
    UUID deviceId,
    String deviceName,
    UUID dataSourceId,
    Kind kind
) {
    public enum Kind {
        SAME_TARGET,
        SHARED_ENDPOINT,
    }
}

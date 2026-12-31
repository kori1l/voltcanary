package com.voltcanary.device.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Reads the position source of many devices at once. */
public final class PositionSources {

    private PositionSources() {}

    public record Request(List<Target> targets) {}

    public record Target(UUID deviceId, String sourceId) {}

    /** @param source the body that the read of one position source returns */
    public record Found(UUID deviceId, Map<String, String> source) {}
}

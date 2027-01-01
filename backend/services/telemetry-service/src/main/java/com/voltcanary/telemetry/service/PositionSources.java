package com.voltcanary.telemetry.service;

import com.voltcanary.common.web.VehiclePositionTargets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Confirms with the device owner that a position source belongs to a device. */
public interface PositionSources {
    /** Checks the user, every device and every source of a fleet together. */
    void requireFleet(String user, List<VehiclePositionTargets.Target> targets);

    /** The same check as {@link #require} for up to 100 devices in one request. */
    void requireAll(Map<UUID, String> sources);

    /** Call only after the public or signed dashboard device authorization. */
    void require(UUID device, String source);
}

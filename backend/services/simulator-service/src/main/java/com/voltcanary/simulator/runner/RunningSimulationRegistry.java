package com.voltcanary.simulator.runner;

import jakarta.annotation.PreDestroy;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import org.springframework.stereotype.Component;

@Component
public class RunningSimulationRegistry {

    private final Map<UUID, ScheduledFuture<?>> byDeviceId = new ConcurrentHashMap<>();

    public boolean putIfAbsent(UUID deviceId, ScheduledFuture<?> future) {
        return byDeviceId.putIfAbsent(deviceId, future) == null;
    }

    public Optional<ScheduledFuture<?>> remove(UUID deviceId) {
        return Optional.ofNullable(byDeviceId.remove(deviceId));
    }

    /** Returns whether this replica had scheduled work for the device. */
    public boolean cancel(UUID deviceId) {
        return remove(deviceId)
            .map(future -> future.cancel(false))
            .isPresent();
    }

    public boolean isRunning(UUID deviceId) {
        return byDeviceId.containsKey(deviceId);
    }

    public int activeCount() {
        return byDeviceId.size();
    }

    @PreDestroy
    public void shutdown() {
        byDeviceId.values().forEach(future -> future.cancel(false));
        byDeviceId.clear();
    }
}

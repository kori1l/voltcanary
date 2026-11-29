package com.voltcanary.device.variable.port;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface VariableDefaultStore {
    record DefaultBinding(String sourceType, Map<String, String> inputPaths, String deviceCursor) {
        public DefaultBinding {
            inputPaths = Map.copyOf(inputPaths);
        }
    }

    Optional<DefaultBinding> find(UUID variable);
    void configure(UUID variable, String sourceType, Map<String, String> paths, UUID actor);
    List<UUID> pendingDevices(UUID account, String type, UUID variable, String cursor);
    List<UUID> activeSources(UUID device, String sourceType);
    void advanceCursor(UUID variable, String cursor);
}

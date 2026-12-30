package com.voltcanary.device.variable.port;

import com.voltcanary.common.events.device.DataSourceType;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface VariableDefaultStore {
    record DefaultBinding(
        DataSourceType sourceType,
        Map<String, String> inputPaths,
        String deviceCursor
    ) {
        public DefaultBinding {
            inputPaths = Map.copyOf(inputPaths);
        }
    }

    Optional<DefaultBinding> find(UUID variable);
    void configure(UUID variable, DataSourceType sourceType, Map<String, String> paths, UUID actor);
    List<UUID> pendingDevices(UUID account, String type, UUID variable, String cursor);
    List<UUID> activeSources(UUID device, DataSourceType sourceType);
    void advanceCursor(UUID variable, String cursor);
}

package com.voltcanary.device.variable.port;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface VariableRolloutStore {
    record Intent(
        UUID id,
        UUID variableId,
        UUID deviceId,
        UUID sourceId,
        int revision,
        int expectedVersion,
        Map<String, String> inputPaths,
        boolean enabled,
        String status,
        String diagnostic
    ) {
        public Intent {
            inputPaths = Map.copyOf(inputPaths);
        }
    }

    void insert(Intent intent, UUID actor);
    Intent find(UUID variable, UUID id);
    String lockStatus(UUID id);
    void update(UUID id, String status, String diagnostic);
    List<Intent> list(UUID variable);
}

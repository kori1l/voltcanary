package com.voltcanary.device.variable.port;

import com.voltcanary.device.variable.domain.VariableRolloutStatus;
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
        VariableRolloutStatus status,
        String diagnostic
    ) {
        public Intent {
            inputPaths = Map.copyOf(inputPaths);
        }
    }

    void insert(Intent intent, UUID actor);
    Intent find(UUID variable, UUID id);
    VariableRolloutStatus lockStatus(UUID id);
    void update(UUID id, VariableRolloutStatus status, String diagnostic);
    List<Intent> list(UUID variable);
}

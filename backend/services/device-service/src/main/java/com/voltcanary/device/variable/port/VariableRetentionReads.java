package com.voltcanary.device.variable.port;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface VariableRetentionReads {
    record Snapshot(List<Map<String, String>> inputPaths, Map<String, Object> currentMapping) {
        public Snapshot {
            inputPaths = inputPaths.stream().map(Map::copyOf).toList();
        }
    }

    Snapshot lockAndRead(UUID source);
}

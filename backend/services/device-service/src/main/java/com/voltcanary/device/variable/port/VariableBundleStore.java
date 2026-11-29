package com.voltcanary.device.variable.port;

import com.voltcanary.common.events.device.SourceProcessingConfigEvent;
import java.util.UUID;

public interface VariableBundleStore {
    long desiredGeneration(UUID source);
    /** Atomic with the caller's binding changes, outbox and source runtime publication. */
    void publish(SourceProcessingConfigEvent event);
}

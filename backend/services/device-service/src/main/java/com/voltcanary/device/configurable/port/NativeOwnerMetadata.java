package com.voltcanary.device.configurable.port;

import com.voltcanary.vcl.VclMetadata;
import java.util.UUID;

public interface NativeOwnerMetadata {
    VclMetadata forActor(UUID account, UUID actor);
    boolean historyReady(com.voltcanary.device.configurable.domain.NativeDataset dataset);
    com.fasterxml.jackson.databind.JsonNode queryCapabilities();
}

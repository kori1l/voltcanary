package com.voltcanary.device.configurable.port;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.device.configurable.domain.NativeDataset;
import com.voltcanary.vcl.VclMetadata;
import java.util.UUID;

public interface NativeOwnerMetadata {
    VclMetadata forActor(UUID account, UUID actor);
    boolean historyReady(NativeDataset dataset);
    JsonNode queryCapabilities();
}

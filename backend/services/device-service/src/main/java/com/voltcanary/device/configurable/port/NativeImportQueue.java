package com.voltcanary.device.configurable.port;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface NativeImportQueue {
    record Pending(UUID id, UUID account, UUID actor, long revision) {}

    List<Pending> pending(Instant now);
    void defer(Pending job, Instant retryAfter);
}

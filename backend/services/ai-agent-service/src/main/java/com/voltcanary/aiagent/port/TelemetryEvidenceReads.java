package com.voltcanary.aiagent.port;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.UUID;

/** Caller-scoped facts about one source revision or one stated interval. */
public interface TelemetryEvidenceReads {
    JsonNode source(UUID deviceId, UUID dataSourceId, long configVersion, String authorization);

    JsonNode interval(
        UUID deviceId,
        String metric,
        Instant from,
        Instant to,
        Double threshold,
        String authorization
    );
}

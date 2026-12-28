package com.voltcanary.aiagent.port;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;

/** Caller-scoped metric discovery; names come from persisted telemetry, not model aliases. */
public interface PrimaryTelemetryReads {
    JsonNode metrics(UUID deviceId, String authorization);
    JsonNode latest(UUID deviceId, String metric, String authorization);
}

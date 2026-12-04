package com.voltcanary.common.events.device;

import com.voltcanary.common.events.telemetry.VariableContract;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Secret-free immutable processing snapshot, distinct from source authorization. */
public record SourceProcessingConfigEvent(
    UUID eventId,
    String eventVersion,
    UUID accountId,
    UUID deviceId,
    UUID dataSourceId,
    String sourceId,
    long generation,
    String digest,
    boolean enabled,
    List<Binding> bindings,
    Instant occurredAt,
    String producer
) {
    public static final String VERSION = "v1";
    public static final int MAX_BINDINGS = 32;
    public static final int MAX_EXPRESSION_NODES = 4096;
    public static final String DIGEST_PATTERN = "[a-f0-9]{64}";

    public SourceProcessingConfigEvent {
        bindings = List.copyOf(bindings);
    }

    public record Binding(VariableContract contract, Map<String, String> inputPaths) {
        public Binding {
            inputPaths = Map.copyOf(inputPaths);
        }
    }
}

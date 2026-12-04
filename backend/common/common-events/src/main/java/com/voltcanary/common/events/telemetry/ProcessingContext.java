package com.voltcanary.common.events.telemetry;

import java.util.UUID;

public record ProcessingContext(
    UUID dataSourceId,
    long generation,
    String digest,
    String inputSchemaVersion,
    boolean historicalImport
) {
    public static final String INPUT_SCHEMA_VERSION = "v1";

    public ProcessingContext(
        UUID dataSourceId,
        long generation,
        String digest,
        String inputSchemaVersion
    ) {
        this(dataSourceId, generation, digest, inputSchemaVersion, false);
    }
}

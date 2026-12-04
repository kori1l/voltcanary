package com.voltcanary.device.configurable.domain;

import java.util.Objects;
import java.util.UUID;

/** Typed durable progress, independent of the stored review and API status union. */
@com.fasterxml.jackson.annotation.JsonInclude(
    com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS
)
public record NativeImportProgress(
    UUID jobId,
    NativeImportProgressState status,
    long revision,
    int committedRows,
    int chunkSize,
    UUID generation,
    long dataVersion,
    String outcomeCode
) {
    public NativeImportProgress {
        Objects.requireNonNull(status);
        Objects.requireNonNull(jobId);
        Objects.requireNonNull(generation);
    }
}

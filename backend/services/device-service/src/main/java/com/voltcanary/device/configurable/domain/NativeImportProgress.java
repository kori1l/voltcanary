package com.voltcanary.device.configurable.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Objects;
import java.util.UUID;

/** Typed durable progress, independent of the stored review and API status union. */
@JsonInclude(JsonInclude.Include.ALWAYS)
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

package com.voltcanary.device.configurable.domain;

import java.time.Instant;
import java.util.Objects;

/** Immutable owner row; original canonical bytes remain intact for integrity and replay. */
public record NativeImportSaved(
    String idempotencyKey,
    String scopeDigest,
    String documentDigest,
    String canonicalDocument,
    String reviewDigest,
    String canonicalPlan,
    String planDigest,
    NativeImportReviewState status,
    String errorsJson,
    String resultJson,
    Instant expiresAt,
    int totalRows,
    int validRows
) {
    public NativeImportSaved {
        Objects.requireNonNull(status);
        Objects.requireNonNull(expiresAt);
    }
}

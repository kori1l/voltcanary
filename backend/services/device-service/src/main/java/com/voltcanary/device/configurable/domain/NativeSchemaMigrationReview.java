package com.voltcanary.device.configurable.domain;

import com.voltcanary.common.business.nativeops.NativeReviewStatus;
import java.time.Instant;
import java.util.UUID;

/** Immutable owning review snapshot; canonical payloads retain their exact persisted bytes. */
public record NativeSchemaMigrationReview(
    UUID id,
    UUID accountId,
    UUID actorId,
    UUID datasetId,
    String reservationKey,
    String reservedFieldsJson,
    UUID newGeneration,
    UUID physicalId,
    UUID receiptId,
    NativeReviewStatus status,
    String scopeDigest,
    UUID expectedGeneration,
    String canonicalRequest,
    String canonicalPlan,
    String requestDigest,
    String planDigest,
    String impactJson,
    String impactDigest,
    String reviewDigest,
    String outcomeCode,
    String resultJson,
    long revision,
    long expectedSchemaRevision,
    long expectedDataVersion,
    Instant expiresAt
) {
    @Override
    public String toString() {
        return "NativeSchemaMigrationReview[id=" + id + ", status=" + status + "]";
    }
}

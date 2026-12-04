package com.voltcanary.device.configurable.adapter;

import com.voltcanary.device.configurable.domain.NativeAccessReviewStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Immutable persisted review metadata; canonical strings retain their original bytes. */
record NativeAccessReviewRow(
    UUID id,
    UUID accountId,
    UUID actorId,
    UUID datasetId,
    UUID workspaceId,
    UUID grantId,
    UUID receiptId,
    String reservationKey,
    String scopeDigest,
    String canonicalDefinition,
    String definitionDigest,
    String reviewDigest,
    NativeAccessReviewStatus status,
    UUID expectedGeneration,
    String membershipDigest,
    String resultJson,
    long expectedSchemaRevision,
    long expectedDataVersion,
    long associationVersion,
    Instant expiresAt
) {
    static NativeAccessReviewRow read(ResultSet row) throws SQLException {
        return new NativeAccessReviewRow(
            row.getObject("id", UUID.class),
            row.getObject("account_id", UUID.class),
            row.getObject("actor_id", UUID.class),
            row.getObject("dataset_id", UUID.class),
            row.getObject("workspace_id", UUID.class),
            row.getObject("grant_id", UUID.class),
            row.getObject("receipt_id", UUID.class),
            row.getString("reservation_key"),
            row.getString("scope_digest"),
            row.getString("canonical_definition"),
            row.getString("definition_digest"),
            row.getString("review_digest"),
            NativeAccessReviewStatus.fromWire(row.getString("status")),
            row.getObject("expected_generation", UUID.class),
            row.getString("membership_digest"),
            row.getString("result_json"),
            row.getLong("expected_schema_revision"),
            row.getLong("expected_data_version"),
            row.getLong("association_version"),
            row.getObject("expires_at", OffsetDateTime.class).toInstant()
        );
    }
}

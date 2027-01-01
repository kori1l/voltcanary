package com.voltcanary.device.configurable.adapter;

import static com.voltcanary.device.configurable.adapter.NativeRowReviewRows.require;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.common.business.nativeops.NativeReviewStatus;
import com.voltcanary.device.configurable.domain.NativeReviewLimits;
import com.voltcanary.device.configurable.domain.NativeRowOutcome;
import com.voltcanary.device.configurable.domain.NativeRowReview;
import com.voltcanary.device.configurable.port.NativeRowReviews;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclDocument;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;

public final class JdbcNativeRowReviews implements NativeRowReviews {

    private final NativeDataTransactions transactions;
    private final Clock clock;

    public JdbcNativeRowReviews(DataSource source, Clock clock) {
        this(clock, NativeDataTransactions.owner(source));
    }

    JdbcNativeRowReviews(Clock clock, NativeDataTransactions transactions) {
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    public NativeRowReview reserve(
        UUID account,
        UUID actor,
        UUID dataset,
        long revision,
        String key
    ) {
        return transactions.run(account, actor, (connection, access) -> {
            String scope = access.digest();
            access.target(dataset);
            NativeSharedMutationChecks.writer(access);
            expire(connection, account);
            UUID existing = reserved(connection, account, actor, dataset, revision, key);
            if (existing != null) {
                var reused = NativeRowReviewRows.locked(connection, account, actor, existing);
                NativeSharedMutationChecks.review(access, reused);
                return reused;
            }
            NativeRowTransactions.head(connection, account, dataset, revision);
            requireCapacity(connection, account);
            UUID id = UUID.randomUUID();
            JdbcNativeDatasetCatalog.execute(
                connection,
                """
                INSERT INTO cfg_row_review(id,account_id,actor_id,dataset_id,schema_revision,mutation_id,created_record_id,receipt_id,
                reservation_key,status,revision,expires_at,scope_digest) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,
                id,
                account,
                actor,
                dataset,
                revision,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                key,
                NativeReviewStatus.RESERVED.name(),
                NativeReviewLimits.INITIAL_REVISION,
                OffsetDateTime.ofInstant(
                    clock.instant().plus(NativeReviewLimits.TTL),
                    ZoneOffset.UTC
                ),
                scope
            );
            return NativeRowReviewRows.locked(connection, account, actor, id);
        });
    }

    private static UUID reserved(
        Connection connection,
        UUID account,
        UUID actor,
        UUID dataset,
        long revision,
        String key
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT id,actor_id,dataset_id,schema_revision FROM cfg_row_review WHERE account_id=? AND reservation_key=?"
            )
        ) {
            query.setObject(1, account);
            query.setString(2, key);
            try (var rows = query.executeQuery()) {
                if (rows.next()) {
                    require(
                        actor.equals(rows.getObject("actor_id", UUID.class)) &&
                            dataset.equals(rows.getObject("dataset_id", UUID.class)) &&
                            revision == rows.getLong("schema_revision"),
                        "IDEMPOTENCY_KEY_REUSED"
                    );
                    return rows.getObject("id", UUID.class);
                }
            }
        }
        return null;
    }

    private static void requireCapacity(Connection connection, UUID account) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT COUNT(*) FROM cfg_row_review WHERE account_id=? AND status IN (?,?,?,?)"
            )
        ) {
            query.setObject(1, account);
            query.setString(2, NativeReviewStatus.RESERVED.name());
            query.setString(3, NativeReviewStatus.PREPARED.name());
            query.setString(4, NativeReviewStatus.APPLYING.name());
            query.setString(5, NativeReviewStatus.UNKNOWN.name());
            try (var rows = query.executeQuery()) {
                rows.next();
                require(
                    rows.getLong(1) < NativeReviewLimits.MAX_ACTIVE_ROW_REVIEWS,
                    "REVIEW_QUOTA"
                );
            }
        }
    }

    @Override
    public NativeRowReview prepare(UUID account, UUID actor, UUID id, VclDocument document) {
        return transactions.run(account, actor, (connection, access) -> {
            String scope = access.digest();
            NativeSharedMutationChecks.writer(access);
            var review = NativeRowReviewRows.locked(connection, account, actor, id);
            NativeSharedMutationChecks.review(access, review);
            require(
                clock.instant().isBefore(review.expiresAt()) &&
                    !(review.status() == NativeReviewStatus.EXPIRED),
                "REVIEW_EXPIRED"
            );
            require(
                List.of(NativeReviewStatus.RESERVED, NativeReviewStatus.PREPARED).contains(
                    review.status()
                ),
                "REVIEW_STATE_CONFLICT"
            );
            requireReserved(document, review);
            var dataset = NativeRowTransactions.head(
                connection,
                account,
                review.datasetId(),
                review.schemaRevision()
            );
            String canonical = NativeMutationValidation.compile(
                connection,
                dataset,
                scope,
                document,
                review.createdRecordId(),
                null,
                access
            );
            long revision =
                review.canonicalDocument() == null ||
                (canonical.equals(review.canonicalDocument()) && scope.equals(review.scopeDigest()))
                    ? review.revision()
                    : Math.addExact(review.revision(), 1);
            String documentDigest = VclCanonical.sha256(canonical);
            String digest = digest(review, revision, documentDigest, scope);
            String semantic = VclCanonical.semanticDigest(
                NativeMutationValidation.PARSER.parse(canonical)
            );
            JdbcNativeDatasetCatalog.execute(
                connection,
                """
                UPDATE cfg_row_review SET status=?,revision=?,canonical_document=?,document_digest=?,semantic_digest=?,
                review_digest=?,scope_digest=?,updated_at=CURRENT_TIMESTAMP WHERE id=?
                """,
                NativeReviewStatus.PREPARED.name(),
                revision,
                canonical,
                documentDigest,
                semantic,
                digest,
                scope,
                id
            );
            return NativeRowReviewRows.locked(connection, account, actor, id);
        });
    }

    /** The document must be written for exactly the identities that the review reserved. */
    private static void requireReserved(VclDocument document, NativeRowReview review) {
        var spec = document.spec();
        require(document.kind() == VclDocument.Kind.MUTATION, "MUTATION_REQUIRED");
        require(
            spec.at("/target/datasetId").asText().equals(review.datasetId().toString()) &&
                spec.at("/target/schemaRevision").asLong() == review.schemaRevision(),
            "RESERVED_RESOURCE_MISMATCH"
        );
        require(
            spec.path("reviewId").asText().equals(review.id().toString()) &&
                spec.path("mutationId").asText().equals(review.mutationId().toString()),
            "RESERVED_RESOURCE_MISMATCH"
        );
        require(
            spec.path("idempotencyKey").asText().equals(review.reservationKey()),
            "IDEMPOTENCY_KEY_REUSED"
        );
    }

    private static String digest(
        NativeRowReview review,
        long revision,
        String documentDigest,
        String scope
    ) {
        return VclCanonical.sha256(
            VclCanonical.encode(
                JsonNodeFactory.instance
                    .objectNode()
                    .put("version", "native-row-review-1")
                    .put("reviewId", review.id().toString())
                    .put("revision", revision)
                    .put("accountId", review.accountId().toString())
                    .put("actorId", review.actorId().toString())
                    .put("documentDigest", documentDigest)
                    .put("scopeDigest", scope)
                    .put("createdRecordId", review.createdRecordId().toString())
                    .put("receiptId", review.receiptId().toString())
                    .put("expiresAt", review.expiresAt().toString())
            )
        );
    }

    @Override
    public NativeRowReview begin(
        UUID account,
        UUID actor,
        UUID id,
        long revision,
        String digest,
        String key
    ) {
        return transactions.run(account, actor, (connection, access) -> {
            String scope = access.digest();
            NativeSharedMutationChecks.writer(access);
            var review = NativeRowReviewRows.locked(connection, account, actor, id);
            NativeSharedMutationChecks.review(access, review);
            require(
                review.revision() == revision && digest.equals(review.reviewDigest()),
                "REVIEW_CONFLICT"
            );
            require(key.equals(review.reservationKey()), "IDEMPOTENCY_KEY_REUSED");
            if (
                List.of(
                    NativeReviewStatus.SUCCEEDED,
                    NativeReviewStatus.APPLYING,
                    NativeReviewStatus.UNKNOWN,
                    NativeReviewStatus.FAILED
                ).contains(review.status())
            ) {
                return review;
            }
            require(clock.instant().isBefore(review.expiresAt()), "REVIEW_EXPIRED");
            require(review.status() == NativeReviewStatus.PREPARED, "REVIEW_STATE_CONFLICT");
            require(scope.equals(review.scopeDigest()), "ACCESS_SCOPE_CHANGED");
            JdbcNativeDatasetCatalog.execute(
                connection,
                "UPDATE cfg_row_review SET status=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",
                NativeReviewStatus.APPLYING.name(),
                id
            );
            return NativeRowReviewRows.locked(connection, account, actor, id);
        });
    }

    @Override
    public NativeRowReview inspect(UUID account, UUID actor, UUID id) {
        return transactions.run(account, actor, (connection, access) -> {
            expire(connection, account);
            var review = NativeRowReviewRows.locked(connection, account, actor, id);
            NativeSharedMutationChecks.review(access, review);
            return review;
        });
    }

    @Override
    public NativeRowReview outcome(
        UUID account,
        UUID actor,
        UUID id,
        NativeRowOutcome outcome,
        String code
    ) {
        NativeReviewStatus status = Objects.requireNonNull(outcome, "outcome").status();
        require(code.matches("[A-Z][A-Z0-9_]{0,63}"), "INVALID_DIAGNOSTIC");
        return transactions.run(account, actor, (connection, access) -> {
            NativeSharedMutationChecks.writer(access);
            var review = NativeRowReviewRows.locked(connection, account, actor, id);
            NativeSharedMutationChecks.review(access, review);
            if (
                List.of(NativeReviewStatus.SUCCEEDED, NativeReviewStatus.FAILED).contains(
                    review.status()
                )
            ) {
                return review;
            }
            require(
                List.of(NativeReviewStatus.APPLYING, NativeReviewStatus.UNKNOWN).contains(
                    review.status()
                ),
                "REVIEW_STATE_CONFLICT"
            );
            JdbcNativeDatasetCatalog.execute(
                connection,
                "UPDATE cfg_row_review SET status=?,outcome_code=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",
                status.name(),
                code,
                id
            );
            return NativeRowReviewRows.locked(connection, account, actor, id);
        });
    }

    private void expire(Connection connection, UUID account) throws SQLException {
        JdbcNativeDatasetCatalog.execute(
            connection,
            "UPDATE cfg_row_review SET status=?,updated_at=CURRENT_TIMESTAMP WHERE account_id=? AND status IN (?,?) AND expires_at<=?",
            NativeReviewStatus.EXPIRED.name(),
            account,
            NativeReviewStatus.RESERVED.name(),
            NativeReviewStatus.PREPARED.name(),
            OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
        );
    }
}

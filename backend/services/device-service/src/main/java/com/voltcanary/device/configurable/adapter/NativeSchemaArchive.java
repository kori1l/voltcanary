package com.voltcanary.device.configurable.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.business.nativeops.NativeReviewStatus;
import com.voltcanary.device.configurable.domain.NativeDataset;
import com.voltcanary.device.configurable.domain.NativeDatasetStatus;
import com.voltcanary.device.configurable.domain.NativeGenerationStatus;
import com.voltcanary.device.configurable.domain.NativeSchemaDataMode;
import com.voltcanary.device.configurable.domain.NativeSchemaMigrationReview;
import com.voltcanary.device.configurable.port.NativeMigrationDependencies;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
final class NativeSchemaArchive {

    private final DataSource source;
    private final Clock clock;
    private final NativeMigrationDependencies dependencies;

    JsonNode apply(
        UUID account,
        UUID actor,
        UUID dataset,
        UUID review,
        long revision,
        String digest,
        String key
    ) {
        var initial = NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            var saved = NativeSchemaMigrationReviews.load(
                connection,
                account,
                actor,
                dataset,
                review
            );
            confirmation(saved, revision, digest, key);
            return saved;
        });
        if (initial.status() == NativeReviewStatus.SUCCEEDED) {
            return NativeSchemaMigrationReviews.view(initial);
        }
        var owners = dependencies.inspect(
            account,
            actor,
            dataset,
            initial.expectedSchemaRevision()
        );
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            var saved = NativeSchemaMigrationReviews.load(
                connection,
                account,
                actor,
                dataset,
                review
            );
            confirmation(saved, revision, digest, key);
            if (saved.status() == NativeReviewStatus.SUCCEEDED) {
                return NativeSchemaMigrationReviews.view(saved);
            }
            require(saved.status() == NativeReviewStatus.PREPARED, "REVIEW_STATE_CONFLICT");
            NativeSchemaMigrationReviews.usable(saved, scope, clock.instant());
            var previous = NativeSchemaMigrationReviews.head(connection, account, dataset, saved);
            requireUnchanged(connection, previous, owners, saved);
            // Account and head fences are shared with reference writers and import dispatch.
            NativeHistoryCapture.retire(connection, previous);
            JdbcNativeDatasetCatalog.execute(
                connection,
                "UPDATE cfg_dataset SET status=?,updated_at=CURRENT_TIMESTAMP WHERE id=? AND account_id=? AND status=?",
                NativeDatasetStatus.ARCHIVED.name(),
                dataset,
                account,
                NativeDatasetStatus.READY.name()
            );
            JdbcNativeDatasetCatalog.execute(
                connection,
                "UPDATE cfg_native_generation SET status=? WHERE dataset_id=? AND account_id=?",
                NativeGenerationStatus.ARCHIVED.name(),
                dataset,
                account
            );
            cancelPending(connection, saved);
            recordSuccess(connection, saved);
            return NativeSchemaMigrationReviews.view(
                NativeSchemaMigrationReviews.load(connection, account, actor, dataset, review)
            );
        });
    }

    private void requireUnchanged(
        Connection connection,
        NativeDataset previous,
        JsonNode owners,
        NativeSchemaMigrationReview saved
    ) throws SQLException {
        var impact = (ObjectNode) NativeMigrationImpact.inspect(
            connection,
            previous,
            null,
            owners,
            clock.instant()
        );
        var reviewed = NativeImportPlans.payload(saved.impactJson(), false);
        for (String field : List.of("sourceRows", "validRows", "dataMode", "errors")) {
            impact.set(field, reviewed.path(field));
        }
        require(
            !impact.path("blocked").asBoolean() &&
                VclCanonical.encode(impact).equals(saved.impactJson()),
            "VALIDATION_STALE"
        );
    }

    private static void cancelPending(
        Connection connection,
        NativeSchemaMigrationReview saved
    ) throws SQLException {
        JdbcNativeDatasetCatalog.execute(
            connection,
            "UPDATE cfg_import_job SET status='CANCELLED' WHERE dataset_id=? AND account_id=? AND status='PREPARED'",
            saved.datasetId(),
            saved.accountId()
        );
        JdbcNativeDatasetCatalog.execute(
            connection,
            "UPDATE cfg_row_review SET status=?,updated_at=CURRENT_TIMESTAMP WHERE dataset_id=? AND account_id=? AND status IN (?,?,?,?)",
            NativeReviewStatus.CANCELLED.name(),
            saved.datasetId(),
            saved.accountId(),
            NativeReviewStatus.RESERVED.name(),
            NativeReviewStatus.PREPARED.name(),
            NativeReviewStatus.APPLYING.name(),
            NativeReviewStatus.UNKNOWN.name()
        );
        JdbcNativeDatasetCatalog.execute(
            connection,
            "UPDATE cfg_native_schema_migration SET status=?,outcome_code='DATASET_ARCHIVED' WHERE dataset_id=? AND account_id=? AND id<>? AND status IN (?,?,?,?)",
            NativeReviewStatus.CANCELLED.name(),
            saved.datasetId(),
            saved.accountId(),
            saved.id(),
            NativeReviewStatus.RESERVED.name(),
            NativeReviewStatus.PREPARED.name(),
            NativeReviewStatus.APPLYING.name(),
            NativeReviewStatus.UNKNOWN.name()
        );
    }

    private static void recordSuccess(
        Connection connection,
        NativeSchemaMigrationReview saved
    ) throws SQLException {
        var receipt = NativeSchemaMigrationReviews.receipt(saved);
        String canonical = VclCanonical.encode(receipt);
        JdbcNativeDatasetCatalog.execute(
            connection,
            "UPDATE cfg_native_schema_migration SET status=?,result_json=?,outcome_code=NULL WHERE id=?",
            NativeReviewStatus.SUCCEEDED.name(),
            canonical,
            saved.id()
        );
        JdbcNativeDatasetCatalog.execute(
            connection,
            "INSERT INTO cfg_outbox(id,account_id,aggregate_id,event_type,payload_json) VALUES(?,?,?,'NATIVE_DATASET_ARCHIVED',?)",
            saved.receiptId(),
            saved.accountId(),
            saved.datasetId(),
            canonical
        );
    }

    private static void confirmation(
        NativeSchemaMigrationReview saved,
        long revision,
        String digest,
        String key
    ) {
        NativeSchemaMigrationReviews.verify(saved);
        require(
            revision == NativeSchemaMigrationLimits.PREPARED_REVIEW_REVISION &&
                revision == saved.revision() &&
                digest != null &&
                digest.equals(saved.reviewDigest()),
            "REVIEW_CONFLICT"
        );
        require(key != null && key.equals(saved.reservationKey()), "IDEMPOTENCY_KEY_REUSED");
        var request = NativeImportPlans.payload(saved.canonicalRequest(), false);
        require(
            NativeSchemaMigrationReviews.mode(request) == NativeSchemaDataMode.ARCHIVE &&
                request.path("schema").isNull(),
            "REVIEW_STATE_CONFLICT"
        );
    }

    private static void require(boolean condition, String code) {
        if (!condition) {
            throw new VclException(code, "");
        }
    }
}

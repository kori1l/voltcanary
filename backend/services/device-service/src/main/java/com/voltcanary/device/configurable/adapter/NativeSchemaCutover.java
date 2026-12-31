package com.voltcanary.device.configurable.adapter;

import com.voltcanary.common.business.nativeops.NativeReviewStatus;
import com.voltcanary.device.configurable.domain.NativeDataset;
import com.voltcanary.device.configurable.domain.NativeDatasetStatus;
import com.voltcanary.device.configurable.domain.NativeGenerationStatus;
import com.voltcanary.device.configurable.domain.NativeIndexStatus;
import com.voltcanary.device.configurable.domain.NativeSchemaMigrationReview;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

/** Makes a verified shadow generation the active one, together with its schema and receipt. */
final class NativeSchemaCutover {

    private NativeSchemaCutover() {}

    static void apply(
        Connection connection,
        NativeDataset previous,
        NativeDataset next,
        NativeSchemaMigrationReview saved
    ) throws SQLException {
        NativeHistoryCapture.retire(connection, previous);
        insertSchema(connection, next);
        switchHead(connection, previous, next);
        switchGenerations(connection, previous, next);
        recordSuccess(connection, next, saved);
    }

    private static void insertSchema(
        Connection connection,
        NativeDataset next
    ) throws SQLException {
        var schema = next.schema();
        JdbcNativeDatasetCatalog.execute(
            connection,
            "INSERT INTO cfg_schema_revision(dataset_id,revision,document_digest,canonical_document) VALUES(?,?,?,?)",
            schema.id(),
            schema.revision(),
            schema.digest(),
            schema.canonical()
        );
        for (var field : schema.fields()) {
            JdbcNativeDatasetCatalog.execute(
                connection,
                "INSERT INTO cfg_field(dataset_id,schema_revision,field_id,definition_json) VALUES(?,?,?,?)",
                schema.id(),
                schema.revision(),
                UUID.fromString(field.path("id").asText()),
                VclCanonical.encode(field)
            );
        }
        for (var index : new NativeSqlLayout(next).indexes()) {
            JdbcNativeDatasetCatalog.execute(
                connection,
                "INSERT INTO cfg_index_manifest(dataset_id,schema_revision,field_id,physical_name,status) VALUES(?,?,?,?,?)",
                schema.id(),
                schema.revision(),
                index.fieldId(),
                index.name(),
                NativeIndexStatus.READY.name()
            );
        }
    }

    private static void switchHead(
        Connection connection,
        NativeDataset previous,
        NativeDataset next
    ) throws SQLException {
        var schema = next.schema();
        try (
            var update = connection.prepareStatement(
                """
                UPDATE cfg_dataset SET schema_revision=?,generation=?,physical_id=?,data_version=?,updated_at=CURRENT_TIMESTAMP
                WHERE id=? AND account_id=? AND schema_revision=? AND generation=? AND data_version=? AND physical_id=? AND status=?
                """
            )
        ) {
            Object[] parameters = {
                schema.revision(),
                next.generation(),
                next.physicalId(),
                next.dataVersion(),
                schema.id(),
                next.accountId(),
                previous.schema().revision(),
                previous.generation(),
                previous.dataVersion(),
                previous.physicalId(),
                NativeDatasetStatus.READY.name(),
            };
            for (int index = 0; index < parameters.length; index++) {
                update.setObject(index + 1, parameters[index]);
            }
            require(
                update.executeUpdate() == NativeSchemaMigrationLimits.MATCHED_HEAD_COUNT,
                "VALIDATION_STALE"
            );
        }
    }

    private static void switchGenerations(
        Connection connection,
        NativeDataset previous,
        NativeDataset next
    ) throws SQLException {
        var schema = next.schema();
        JdbcNativeDatasetCatalog.execute(
            connection,
            "UPDATE cfg_native_generation SET status=?,retired_at=CURRENT_TIMESTAMP WHERE dataset_id=? AND generation=? AND status=?",
            NativeGenerationStatus.RETIRED.name(),
            schema.id(),
            previous.generation(),
            NativeGenerationStatus.ACTIVE.name()
        );
        JdbcNativeDatasetCatalog.execute(
            connection,
            "UPDATE cfg_native_generation SET status=? WHERE dataset_id=? AND generation=? AND status=?",
            NativeGenerationStatus.ACTIVE.name(),
            schema.id(),
            next.generation(),
            NativeGenerationStatus.READY.name()
        );
    }

    private static void recordSuccess(
        Connection connection,
        NativeDataset next,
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
            "INSERT INTO cfg_outbox(id,account_id,aggregate_id,event_type,payload_json) VALUES(?,?,?,'NATIVE_SCHEMA_MIGRATED',?)",
            saved.receiptId(),
            next.accountId(),
            next.schema().id(),
            canonical
        );
    }

    private static void require(boolean condition, String code) {
        if (!condition) {
            throw new VclException(code, "");
        }
    }
}

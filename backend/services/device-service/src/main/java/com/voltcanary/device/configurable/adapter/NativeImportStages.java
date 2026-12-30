package com.voltcanary.device.configurable.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.common.events.JsonIntegerRange;
import com.voltcanary.device.configurable.domain.NativeDataset;
import com.voltcanary.device.configurable.domain.NativeDatasetStatus;
import com.voltcanary.device.configurable.domain.NativeGenerationStatus;
import com.voltcanary.device.configurable.domain.NativeImportLimits;
import com.voltcanary.device.configurable.domain.NativeImportReviewState;
import com.voltcanary.device.configurable.domain.NativeIndexStatus;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclImportMode;
import com.voltcanary.vcl.VclParser;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import javax.sql.DataSource;

/** Recoverable shadow provisioning precedes the single atomic active-head/receipt cutover. */
final class NativeImportStages {

    private static final VclParser PARSER = new VclParser();

    private record Preparation(NativeDataset stage, JsonNode rows) {}

    private NativeImportStages() {}

    private static void createShadow(
        Connection connection,
        Preparation prepared,
        UUID account,
        UUID actor,
        UUID datasetId,
        UUID job
    ) throws SQLException {
        // A second apply can also observe PROVISIONING. Serialize the shadow DDL
        // on the same job row so concurrent PostgreSQL catalog inserts cannot race.
        var current = JdbcNativeImports.job(connection, account, actor, datasetId, job);
        if (current.status() == NativeImportReviewState.SUCCEEDED) {
            connection.commit();
            return;
        }
        require(current.status() == NativeImportReviewState.PREPARED, "REVIEW_STATE_CONFLICT");
        var layout = new NativeSqlLayout(prepared.stage());
        JdbcNativeDatasetCatalog.execute(connection, layout.createTable());
        if (prepared.stage().schema().history()) JdbcNativeDatasetCatalog.execute(
            connection,
            layout.createHistory()
        );
        for (var index : layout.indexes())
            JdbcNativeDatasetCatalog.execute(connection, layout.createIndex(index));
        NativeCatalogReadiness.verify(connection, layout);
        connection.commit();
    }

    static void provision(
        DataSource source,
        Clock clock,
        UUID account,
        UUID actor,
        UUID datasetId,
        UUID job,
        String digest,
        String key
    ) {
        var prepared = NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            var saved = JdbcNativeImports.job(connection, account, actor, datasetId, job);
            NativeImportIntegrity.verify(job, account, actor, saved);
            var importStatus = saved.status();
            require(saved.reviewDigest().equals(digest), "REVIEW_CONFLICT");
            require(saved.idempotencyKey().equals(key), "IDEMPOTENCY_KEY_REUSED");
            if (importStatus == NativeImportReviewState.SUCCEEDED) return null;
            var document = PARSER.parse(saved.canonicalDocument());
            if (document.importMode() != VclImportMode.STAGED_REPLACE) return null;
            require(importStatus == NativeImportReviewState.PREPARED, "REVIEW_STATE_CONFLICT");
            require(clock.instant().isBefore(saved.expiresAt()), "REVIEW_EXPIRED");
            require(scope.equals(saved.scopeDigest()), "ACCESS_SCOPE_CHANGED");
            require(
                VclCanonical.sha256(saved.canonicalDocument()).equals(saved.documentDigest()) &&
                    VclCanonical.sha256(saved.canonicalPlan()).equals(saved.planDigest()),
                "IMPORT_INTEGRITY"
            );
            var old = NativeRowTransactions.head(
                connection,
                account,
                datasetId,
                document.spec().at("/target/schemaRevision").longValue()
            );
            require(
                old
                    .generation()
                    .toString()
                    .equals(document.spec().at("/targetPrecondition/generation").asText()) &&
                    old.dataVersion() ==
                        document.spec().at("/targetPrecondition/dataVersion").longValue(),
                "VALIDATION_STALE"
            );
            var rows = NativeImportPlans.decode(saved.canonicalPlan());
            var stage = stage(connection, old, job, rows.get(NativeImportLimits.PLAN_HEADER_INDEX));
            NativeImportPlans.recheck(connection, old, scope, rows);
            NativeGenerationStatus status = status(connection, stage, job);
            if (status == NativeGenerationStatus.READY) {
                NativeStageRows.verify(connection, stage, rows);
                return null;
            }
            require(status == NativeGenerationStatus.PROVISIONING, "STAGE_STATE_CONFLICT");
            return new Preparation(stage, rows);
        });
        if (prepared == null) return;
        // H2 DDL commits implicitly. Never execute shadow DDL inside the active data transaction.
        // All names are reserved in the durable journal, and no public read routes to this table.
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            JdbcNativeDatasetCatalog.timeouts(connection);
            if (connection.getMetaData().dataDefinitionCausesTransactionCommit()) {
                // An embedded H2 connection releases row locks on the first DDL statement.
                synchronized (source) {
                    createShadow(connection, prepared, account, actor, datasetId, job);
                }
            } else {
                createShadow(connection, prepared, account, actor, datasetId, job);
            }
        } catch (SQLException failure) {
            throw NativeRowTransactions.failure(failure);
        }
        NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            var saved = JdbcNativeImports.job(connection, account, actor, datasetId, job);
            NativeImportIntegrity.verify(job, account, actor, saved);
            var importStatus = saved.status();
            if (importStatus == NativeImportReviewState.SUCCEEDED) return null;
            require(importStatus == NativeImportReviewState.PREPARED, "REVIEW_STATE_CONFLICT");
            require(clock.instant().isBefore(saved.expiresAt()), "REVIEW_EXPIRED");
            require(scope.equals(saved.scopeDigest()), "ACCESS_SCOPE_CHANGED");
            var document = PARSER.parse(saved.canonicalDocument());
            var old = NativeRowTransactions.head(
                connection,
                account,
                datasetId,
                document.spec().at("/target/schemaRevision").longValue()
            );
            require(
                old
                    .generation()
                    .toString()
                    .equals(document.spec().at("/targetPrecondition/generation").asText()) &&
                    old.dataVersion() ==
                        document.spec().at("/targetPrecondition/dataVersion").longValue(),
                "VALIDATION_STALE"
            );
            var stage = stage(
                connection,
                old,
                job,
                prepared.rows().get(NativeImportLimits.PLAN_HEADER_INDEX)
            );
            var generationStatus = status(connection, stage, job);
            if (generationStatus == NativeGenerationStatus.READY) NativeStageRows.verify(
                connection,
                stage,
                prepared.rows()
            );
            else {
                require(
                    generationStatus == NativeGenerationStatus.PROVISIONING,
                    "STAGE_STATE_CONFLICT"
                );
                NativeImportPlans.recheck(connection, old, scope, prepared.rows());
                NativeStageRows.populate(connection, stage, prepared.rows());
                NativeStageRows.verify(connection, stage, prepared.rows());
                JdbcNativeDatasetCatalog.execute(
                    connection,
                    "UPDATE cfg_native_generation SET status=? WHERE dataset_id=? AND generation=? AND import_job_id=?",
                    NativeGenerationStatus.READY.name(),
                    datasetId,
                    stage.generation(),
                    job
                );
            }
            return null;
        });
    }

    static void cutover(
        Connection connection,
        NativeDataset old,
        UUID job,
        JsonNode rows
    ) throws SQLException {
        NativeHistoryCapture.ensure(connection, old);
        var manifest = rows.get(NativeImportLimits.PLAN_HEADER_INDEX);
        var stage = stage(connection, old, job, manifest);
        require(
            status(connection, stage, job) == NativeGenerationStatus.READY,
            "STAGE_STATE_CONFLICT"
        );
        NativeStageRows.checkOriginal(connection, old, rows);
        NativeStageRows.verify(connection, stage, rows);
        NativeStageRows.checkReferences(connection, old, rows, manifest.path("removed"));
        NativeStageRows.tombstones(connection, old, manifest.path("removed"));
        NativeHistoryCapture.retire(connection, old);
        require(old.dataVersion() < JsonIntegerRange.MAX_SAFE_INTEGER, "DATA_VERSION_LIMIT");
        try (
            var update = connection.prepareStatement(
                """
                UPDATE cfg_dataset SET generation=?,physical_id=?,data_version=data_version+1,updated_at=CURRENT_TIMESTAMP
                WHERE id=? AND account_id=? AND generation=? AND physical_id=? AND data_version=? AND status=?
                """
            )
        ) {
            update.setObject(1, stage.generation());
            update.setObject(2, stage.physicalId());
            update.setObject(3, old.schema().id());
            update.setObject(4, old.accountId());
            update.setObject(5, old.generation());
            update.setObject(6, old.physicalId());
            update.setLong(7, old.dataVersion());
            update.setString(8, NativeDatasetStatus.READY.name());
            require(update.executeUpdate() == 1, "VALIDATION_STALE");
        }
        JdbcNativeDatasetCatalog.execute(
            connection,
            "UPDATE cfg_native_generation SET status=?,retired_at=CURRENT_TIMESTAMP WHERE dataset_id=? AND generation=? AND status=?",
            NativeGenerationStatus.RETIRED.name(),
            old.schema().id(),
            old.generation(),
            NativeGenerationStatus.ACTIVE.name()
        );
        JdbcNativeDatasetCatalog.execute(
            connection,
            "UPDATE cfg_native_generation SET status=? WHERE dataset_id=? AND generation=? AND status=?",
            NativeGenerationStatus.ACTIVE.name(),
            old.schema().id(),
            stage.generation(),
            NativeGenerationStatus.READY.name()
        );
        for (var index : new NativeSqlLayout(stage).indexes()) {
            JdbcNativeDatasetCatalog.execute(
                connection,
                "UPDATE cfg_index_manifest SET physical_name=?,status=? WHERE dataset_id=? AND schema_revision=? AND field_id=?",
                index.name(),
                NativeIndexStatus.READY.name(),
                stage.schema().id(),
                stage.schema().revision(),
                index.fieldId()
            );
        }
        var result = JsonNodeFactory.instance
            .objectNode()
            .put("jobId", job.toString())
            .put("datasetId", old.schema().id().toString())
            .put("generation", stage.generation().toString())
            .put("previousGeneration", old.generation().toString())
            .put("dataVersion", old.dataVersion() + 1);
        var receipts = result.putArray("rows");
        for (var row : rows)
            if (row.has("document")) receipts.addObject().set("recordId", row.path("recordId"));
        int index = 0;
        for (var row : rows)
            if (row.has("document")) (
                (com.fasterxml.jackson.databind.node.ObjectNode) receipts.get(index++)
            ).put("recordVersion", Long.toString(NativeStageRows.version(row)));
        result.set("removed", manifest.path("removed"));
        String receipt = VclCanonical.encode(result);
        JdbcNativeDatasetCatalog.execute(
            connection,
            "UPDATE cfg_import_job SET status=?,result_json=? WHERE id=?",
            NativeImportReviewState.SUCCEEDED.name(),
            receipt,
            job
        );
        JdbcNativeDatasetCatalog.execute(
            connection,
            "INSERT INTO cfg_outbox(id,account_id,aggregate_id,event_type,payload_json) VALUES(?,?,?,'NATIVE_GENERATION_REPLACED',?)",
            job,
            old.accountId(),
            old.schema().id(),
            receipt
        );
    }

    private static NativeDataset stage(
        Connection connection,
        NativeDataset old,
        UUID job,
        JsonNode manifest
    ) throws SQLException {
        require(
            manifest != null &&
                manifest.path("profile").asText().equals(NativeImportLimits.REPLACEMENT_PROFILE),
            "STAGE_INTEGRITY"
        );
        var stage = new NativeDataset(
            old.accountId(),
            UUID.fromString(manifest.path("generation").asText()),
            old.dataVersion() + 1,
            old.recordIdFieldId(),
            old.schema(),
            UUID.fromString(manifest.path("physicalId").asText())
        );
        status(connection, stage, job);
        return stage;
    }

    private static NativeGenerationStatus status(
        Connection connection,
        NativeDataset stage,
        UUID job
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                """
                SELECT status FROM cfg_native_generation WHERE dataset_id=? AND generation=? AND physical_id=?
                AND account_id=? AND schema_revision=? AND import_job_id=? FOR UPDATE
                """
            )
        ) {
            query.setObject(1, stage.schema().id());
            query.setObject(2, stage.generation());
            query.setObject(3, stage.physicalId());
            query.setObject(4, stage.accountId());
            query.setLong(5, stage.schema().revision());
            query.setObject(6, job);
            try (var rows = query.executeQuery()) {
                require(rows.next(), "STAGE_INTEGRITY");
                return NativeGenerationStatus.valueOf(rows.getString(1));
            }
        }
    }

    private static void require(boolean condition, String code) {
        if (!condition) throw new VclException(code, "");
    }
}

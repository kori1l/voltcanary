package com.voltcanary.device.configurable.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.events.JsonIntegerRange;
import com.voltcanary.device.configurable.domain.NativeDataset;
import com.voltcanary.device.configurable.domain.NativeImportLimits;
import com.voltcanary.device.configurable.domain.NativeImportProgress;
import com.voltcanary.device.configurable.domain.NativeImportProgressState;
import com.voltcanary.device.configurable.domain.NativeImportReviewState;
import com.voltcanary.device.configurable.domain.NativeImportSaved;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclDocument;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclImportMode;
import com.voltcanary.vcl.VclMutationOperation;
import com.voltcanary.vcl.VclParser;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;

/** Durable bounded chunk transitions: each local data/receipt/outbox/progress commit is atomic. */
final class NativeImportChunks {

    private static final String CHUNK_EVENT_ID_PREFIX = "NATIVE_IMPORT_CHUNK/1:";
    private static final VclParser PARSER = new VclParser();
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    /** Rows {@code from} to {@code through} of a job, written under one progress revision. */
    private record Chunk(UUID job, int index, int from, int through, long revision) {}

    private NativeImportChunks() {}

    static void start(
        Connection connection,
        NativeDataset dataset,
        UUID actor,
        UUID job
    ) throws SQLException {
        if (progress(connection, job) != null) {
            return;
        }
        try (
            var query = connection.prepareStatement(
                "SELECT valid_rows FROM cfg_import_job WHERE id=?"
            )
        ) {
            query.setObject(1, job);
            try (var rows = query.executeQuery()) {
                require(rows.next(), "IMPORT_UNAVAILABLE");
                long batches = Math.ceilDiv((long) rows.getInt(1), NativeImportLimits.CHUNK_ROWS);
                require(
                    dataset.dataVersion() <= JsonIntegerRange.MAX_SAFE_INTEGER - batches,
                    "DATA_VERSION_LIMIT"
                );
            }
        }
        JdbcNativeDatasetCatalog.execute(
            connection,
            """
            INSERT INTO cfg_import_progress(job_id,account_id,actor_id,status,revision,next_row,chunk_size,generation,expected_data_version)
            VALUES(?,?,?,?,?,?,?,?,?)
            """,
            job,
            dataset.accountId(),
            actor,
            NativeImportProgressState.RUNNING.name(),
            NativeImportLimits.INITIAL_PROGRESS_REVISION,
            NativeImportLimits.NO_COMMITTED_ROWS,
            NativeImportLimits.CHUNK_ROWS,
            dataset.generation(),
            dataset.dataVersion()
        );
    }

    static JsonNode result(String canonical) {
        return NativeImportPlans.payload(canonical, false);
    }

    static NativeImportProgress progress(Connection connection, UUID job) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT * FROM cfg_import_progress WHERE job_id=?"
            )
        ) {
            query.setObject(1, job);
            try (var rows = query.executeQuery()) {
                if (!rows.next()) {
                    return null;
                }
                return new NativeImportProgress(
                    job,
                    NativeImportProgressState.fromStored(rows.getString("status")),
                    rows.getLong("revision"),
                    rows.getInt("next_row"),
                    rows.getInt("chunk_size"),
                    rows.getObject("generation", UUID.class),
                    rows.getLong("expected_data_version"),
                    rows.getString("outcome_code")
                );
            }
        }
    }

    static void advance(
        DataSource source,
        Clock clock,
        UUID account,
        UUID actor,
        UUID job,
        long expectedRevision
    ) {
        require(
            expectedRevision >= NativeImportLimits.INITIAL_PROGRESS_REVISION,
            "JOB_REVISION_INVALID"
        );
        try {
            NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
                advance(connection, clock, scope, account, actor, job, expectedRevision);
                return null;
            });
        } catch (VclException failure) {
            if (
                List.of(
                    "ROW_COMMIT_UNCERTAIN",
                    "NATIVE_STORAGE_UNAVAILABLE",
                    "NATIVE_CATALOG_DRIFT",
                    "IMPORT_INTEGRITY",
                    "ACCOUNT_ACCESS_REVOKED",
                    "JOB_UNAVAILABLE",
                    "JOB_CONFLICT"
                ).contains(failure.code())
            ) {
                throw failure;
            }
            fail(source, account, actor, job, expectedRevision, failure.code());
        }
    }

    private static void advance(
        Connection connection,
        Clock clock,
        String scope,
        UUID account,
        UUID actor,
        UUID job,
        long expectedRevision
    ) throws SQLException {
        UUID datasetId = NativeImportJobs.jobDataset(connection, account, actor, job);
        var saved = NativeImportJobs.job(connection, account, actor, datasetId, job);
        NativeImportIntegrity.verify(job, account, actor, saved);
        var progress = progress(connection, job);
        require(progress != null, "JOB_UNAVAILABLE");
        require(expectedRevision <= progress.revision(), "JOB_CONFLICT");
        if (
            expectedRevision < progress.revision() ||
            progress.status() != NativeImportProgressState.RUNNING
        ) {
            return;
        }
        requireApplicable(saved, scope, clock);
        var document = PARSER.parse(saved.canonicalDocument());
        require(document.importMode() == VclImportMode.CHUNKED_UPSERT, "JOB_STATE_CONFLICT");
        var current = expectedHead(connection, account, datasetId, document, progress);
        var plan = NativeImportPlans.decode(saved.canonicalPlan());
        var records = new ArrayList<JsonNode>();
        plan.forEach(row -> {
            if (row.has("document")) {
                records.add(row);
            }
        });
        int from = progress.committedRows();
        require(from >= 0 && from <= records.size(), "IMPORT_INTEGRITY");
        require(progress.chunkSize() == NativeImportLimits.CHUNK_ROWS, "IMPORT_INTEGRITY");
        var prior = previous(connection, current, job, document.spec(), records, from);
        var references = NativeImportReferences.recheck(
            connection,
            current,
            plan,
            current.dataVersion(),
            prior
        );
        int through = Math.min(from + progress.chunkSize(), records.size());
        if (from == through) {
            finish(
                connection,
                current,
                job,
                records.size(),
                progress.revision() + NativeImportLimits.PROGRESS_REVISION_STEP
            );
            return;
        }
        var effective = mutations(
            connection,
            current,
            scope,
            records.subList(from, through),
            references
        );
        var chunk = new Chunk(job, from / progress.chunkSize(), from, through, expectedRevision);
        var receipt = write(connection, current, chunk, records, effective);
        record(connection, current, chunk, receipt);
        if (through == records.size()) {
            var head = new NativeDataset(
                account,
                current.generation(),
                current.dataVersion() + NativeImportLimits.BATCH_DATA_VERSION_STEP,
                current.recordIdFieldId(),
                current.schema(),
                current.physicalId()
            );
            finish(
                connection,
                head,
                job,
                records.size(),
                expectedRevision + NativeImportLimits.PROGRESS_REVISION_STEP
            );
        }
    }

    private static NativeDataset expectedHead(
        Connection connection,
        UUID account,
        UUID datasetId,
        VclDocument document,
        NativeImportProgress progress
    ) throws SQLException {
        var current = NativeRowTransactions.head(
            connection,
            account,
            datasetId,
            document.spec().at("/target/schemaRevision").longValue()
        );
        require(
            current.generation().equals(progress.generation()) &&
                current.dataVersion() == progress.dataVersion(),
            "TARGET_CONFLICT"
        );
        return current;
    }

    private static void requireApplicable(NativeImportSaved saved, String scope, Clock clock) {
        require(saved.status() == NativeImportReviewState.PREPARED, "REVIEW_STATE_CONFLICT");
        require(clock.instant().isBefore(saved.expiresAt()), "REVIEW_EXPIRED");
        require(scope.equals(saved.scopeDigest()), "ACCESS_SCOPE_CHANGED");
    }

    /** The reviewed mutations of one chunk, compiled again for the current data version. */
    private static List<JsonNode> mutations(
        Connection connection,
        NativeDataset current,
        String scope,
        List<JsonNode> records,
        NativeImportReferences references
    ) throws SQLException {
        var effective = new ArrayList<JsonNode>();
        for (var row : records) {
            var mutation = PARSER.parse(row.path("document").asText()).json();
            ((ObjectNode) mutation.at("/spec/targetPrecondition")).put(
                "dataVersion",
                current.dataVersion()
            );
            var typed = PARSER.parse(mutation.toString());
            String canonical = NativeMutationValidation.compile(
                connection,
                current,
                scope,
                typed,
                UUID.fromString(row.path("recordId").asText()),
                references
            );
            var spec = PARSER.parse(canonical).spec();
            if (row.has("matchedRowVersion")) {
                ((ObjectNode) spec)
                    .put("operation", VclMutationOperation.UPDATE.name())
                    .set("expectedRowVersion", row.path("matchedRowVersion"));
            }
            effective.add(spec);
        }
        return effective;
    }

    private static ObjectNode write(
        Connection connection,
        NativeDataset current,
        Chunk chunk,
        List<JsonNode> records,
        List<JsonNode> effective
    ) throws SQLException {
        var receipt = JSON.objectNode()
            .put("jobId", chunk.job().toString())
            .put("chunkIndex", chunk.index())
            .put("fromRow", chunk.from())
            .put("throughRow", chunk.through())
            .put("generation", current.generation().toString())
            .put("dataVersion", current.dataVersion() + NativeImportLimits.BATCH_DATA_VERSION_STEP);
        var outcomes = receipt.putArray("rows");
        for (int i = chunk.from(); i < chunk.through(); i++) {
            var changed = NativeRowDml.mutate(
                connection,
                current,
                effective.get(i - chunk.from()),
                UUID.fromString(records.get(i).path("recordId").asText()),
                false
            );
            outcomes
                .addObject()
                .put("recordId", changed.recordId().toString())
                .put("recordVersion", Long.toString(changed.recordVersion()));
        }
        return receipt;
    }

    private static void record(
        Connection connection,
        NativeDataset current,
        Chunk chunk,
        ObjectNode receipt
    ) throws SQLException {
        NativeRowDml.advanceHead(connection, current);
        String bytes = VclCanonical.encode(receipt);
        JdbcNativeDatasetCatalog.execute(
            connection,
            "INSERT INTO cfg_import_chunk(job_id,chunk_index,from_row,through_row,payload_digest,result_json) VALUES(?,?,?,?,?,?)",
            chunk.job(),
            chunk.index(),
            chunk.from(),
            chunk.through(),
            VclCanonical.sha256(bytes),
            bytes
        );
        UUID event = UUID.nameUUIDFromBytes(
            (CHUNK_EVENT_ID_PREFIX + chunk.job() + ":" + chunk.index()).getBytes(
                StandardCharsets.UTF_8
            )
        );
        JdbcNativeDatasetCatalog.execute(
            connection,
            "INSERT INTO cfg_outbox(id,account_id,aggregate_id,event_type,payload_json) VALUES(?,?,?,'NATIVE_IMPORT_CHUNK_COMMITTED',?)",
            event,
            current.accountId(),
            current.schema().id(),
            bytes
        );
        JdbcNativeDatasetCatalog.execute(
            connection,
            "UPDATE cfg_import_progress SET next_row=?,expected_data_version=?,revision=revision+?,outcome_code=NULL,worker_retry_after=NULL,updated_at=CURRENT_TIMESTAMP WHERE job_id=? AND revision=?",
            chunk.through(),
            current.dataVersion() + NativeImportLimits.BATCH_DATA_VERSION_STEP,
            NativeImportLimits.PROGRESS_REVISION_STEP,
            chunk.job(),
            chunk.revision()
        );
    }

    private static Map<UUID, Long> previous(
        Connection connection,
        NativeDataset current,
        UUID job,
        JsonNode spec,
        List<JsonNode> plan,
        int through
    ) throws SQLException {
        var versions = new LinkedHashMap<UUID, Long>();
        int next = 0,
            index = 0;
        long version = spec.at("/targetPrecondition/dataVersion").longValue();
        try (
            var query = connection.prepareStatement(
                "SELECT * FROM cfg_import_chunk WHERE job_id=? ORDER BY chunk_index"
            )
        ) {
            query.setObject(1, job);
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    String bytes = rows.getString("result_json");
                    require(
                        VclCanonical.sha256(bytes).equals(rows.getString("payload_digest")),
                        "IMPORT_INTEGRITY"
                    );
                    JsonNode receipt = result(bytes);
                    require(
                        rows.getInt("chunk_index") == index++ &&
                            rows.getInt("from_row") == next &&
                            receipt.path("jobId").asText().equals(job.toString()) &&
                            receipt.path("fromRow").intValue() == next &&
                            receipt.path("chunkIndex").intValue() == index - 1 &&
                            receipt
                                .path("generation")
                                .asText()
                                .equals(current.generation().toString()) &&
                            receipt.path("dataVersion").longValue() == ++version,
                        "IMPORT_INTEGRITY"
                    );
                    int end = rows.getInt("through_row");
                    require(
                        end > next &&
                            end <= through &&
                            receipt.path("throughRow").intValue() == end &&
                            receipt.path("rows").size() == end - next,
                        "IMPORT_INTEGRITY"
                    );
                    for (int ordinal = next; ordinal < end; ordinal++) {
                        var row = receipt.path("rows").get(ordinal - next);
                        require(
                            row.path("recordId").equals(plan.get(ordinal).path("recordId")) &&
                                row
                                    .path("recordVersion")
                                    .asText()
                                    .equals(
                                        Long.toString(NativeStageRows.version(plan.get(ordinal)))
                                    ),
                            "IMPORT_INTEGRITY"
                        );
                        versions.put(
                            UUID.fromString(row.path("recordId").asText()),
                            Long.parseLong(row.path("recordVersion").asText())
                        );
                    }
                    next = end;
                }
            }
        }
        require(next == through && current.dataVersion() == version, "IMPORT_INTEGRITY");
        return versions;
    }

    private static void finish(
        Connection connection,
        NativeDataset current,
        UUID job,
        int rows,
        long revision
    ) throws SQLException {
        var receipt = JSON.objectNode()
            .put("jobId", job.toString())
            .put("datasetId", current.schema().id().toString())
            .put("generation", current.generation().toString())
            .put("dataVersion", current.dataVersion())
            .put("committedRows", rows)
            .put("atomic", false);
        var chunks = receipt.putArray("chunks");
        try (
            var query = connection.prepareStatement(
                "SELECT chunk_index,payload_digest,result_json FROM cfg_import_chunk WHERE job_id=? ORDER BY chunk_index"
            )
        ) {
            query.setObject(1, job);
            try (var records = query.executeQuery()) {
                while (records.next()) {
                    String bytes = records.getString("result_json");
                    require(
                        VclCanonical.sha256(bytes).equals(records.getString("payload_digest")),
                        "IMPORT_INTEGRITY"
                    );
                    chunks.add(result(bytes));
                }
            }
        }
        String bytes = VclCanonical.encode(receipt);
        JdbcNativeDatasetCatalog.execute(
            connection,
            "UPDATE cfg_import_progress SET status=?,revision=?,outcome_code=NULL,updated_at=CURRENT_TIMESTAMP WHERE job_id=?",
            NativeImportProgressState.SUCCEEDED.name(),
            revision,
            job
        );
        JdbcNativeDatasetCatalog.execute(
            connection,
            "UPDATE cfg_import_job SET status=?,result_json=? WHERE id=?",
            NativeImportReviewState.SUCCEEDED.name(),
            bytes,
            job
        );
        JdbcNativeDatasetCatalog.execute(
            connection,
            "INSERT INTO cfg_outbox(id,account_id,aggregate_id,event_type,payload_json) VALUES(?,?,?,'NATIVE_IMPORT_COMPLETED',?)",
            job,
            current.accountId(),
            current.schema().id(),
            bytes
        );
    }

    private static void fail(
        DataSource source,
        UUID account,
        UUID actor,
        UUID job,
        long revision,
        String code
    ) {
        NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            UUID dataset = NativeImportJobs.jobDataset(connection, account, actor, job);
            NativeImportJobs.job(connection, account, actor, dataset, job);
            var progress = progress(connection, job);
            if (
                progress == null ||
                progress.revision() != revision ||
                progress.status() != NativeImportProgressState.RUNNING
            ) {
                return null;
            }
            NativeImportProgressState status =
                progress.committedRows() == NativeImportLimits.NO_COMMITTED_ROWS
                    ? NativeImportProgressState.FAILED
                    : NativeImportProgressState.PARTIAL;
            JdbcNativeDatasetCatalog.execute(
                connection,
                "UPDATE cfg_import_progress SET status=?,outcome_code=?,revision=revision+?,updated_at=CURRENT_TIMESTAMP WHERE job_id=?",
                status.name(),
                code,
                NativeImportLimits.PROGRESS_REVISION_STEP,
                job
            );
            return null;
        });
    }

    private static void require(boolean condition, String code) {
        if (!condition) {
            throw new VclException(code, "");
        }
    }
}

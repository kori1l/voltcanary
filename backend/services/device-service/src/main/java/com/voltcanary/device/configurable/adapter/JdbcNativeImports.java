package com.voltcanary.device.configurable.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.device.configurable.domain.NativeDataset;
import com.voltcanary.device.configurable.domain.NativeGenerationStatus;
import com.voltcanary.device.configurable.domain.NativeImport;
import com.voltcanary.device.configurable.domain.NativeImportLimits;
import com.voltcanary.device.configurable.domain.NativeImportProgressState;
import com.voltcanary.device.configurable.domain.NativeImportReviewState;
import com.voltcanary.device.configurable.domain.NativeImportSaved;
import com.voltcanary.device.configurable.port.NativeImports;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclDocument;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclImportMode;
import com.voltcanary.vcl.VclMetadata;
import com.voltcanary.vcl.VclMutationOperation;
import com.voltcanary.vcl.VclParser;
import com.voltcanary.vcl.VclRegistry;
import com.voltcanary.vcl.VclUnits;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import lombok.RequiredArgsConstructor;

/** Bounded owner-local import: immutable artifact/manifest, current authority, atomic data/receipt/outbox. */
@RequiredArgsConstructor
public final class JdbcNativeImports implements NativeImports {

    private static final VclParser PARSER = new VclParser();
    private static final VclCompiler COMPILER = new VclCompiler(
        new VclRegistry(PARSER),
        VclUnits.standard()
    );
    private static final Duration REVIEW_TTL = Duration.ofMinutes(15);

    /** The document as the user sent it, under its idempotency key. */
    private record Submission(String key, String canonical, String digest) {}

    private final DataSource source;
    private final Clock clock;

    @Override
    public Artifact upload(UUID account, UUID actor, String key, byte[] bytes) {
        require(
            bytes != null && bytes.length <= NativeImportLimits.MAX_SOURCE_BYTES,
            "LIMIT_EXCEEDED"
        );
        key(key);
        byte[] content = bytes.clone();
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) ->
            NativeImportArtifacts.store(connection, clock.instant(), account, actor, key, content)
        );
    }

    @Override
    public NativeImport validate(
        UUID account,
        UUID actor,
        UUID datasetId,
        String key,
        VclDocument document
    ) {
        key(key);
        com.voltcanary.device.configurable.domain.NativeImportPolicy.validate(document, datasetId);
        var spec = document.spec();
        String supplied = VclCanonical.encode(document.json());
        String suppliedDigest = VclCanonical.sha256(supplied);
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            UUID existing = existing(connection, account, actor, key, suppliedDigest);
            if (existing != null) {
                return NativeImportJobs.view(connection, account, actor, datasetId, existing);
            }
            NativeImportJobs.requireCapacity(connection, account, clock.instant());
            var dataset = NativeRowTransactions.head(
                connection,
                account,
                datasetId,
                spec.at("/target/schemaRevision").longValue()
            );
            UUID artifactId = UUID.fromString(spec.path("artifactId").asText());
            byte[] bytes = NativeImportArtifacts.read(
                connection,
                clock.instant(),
                account,
                actor,
                artifactId,
                spec.path("artifactSha256").asText()
            );
            var owners = NativeImportReferences.owners(connection, dataset, spec);
            COMPILER.compile(
                document,
                metadata(dataset, scope, artifactId, NativeImportArtifacts.sha(bytes), owners)
            );
            UUID id = UUID.randomUUID();
            var validation = NativeImportPlans.validate(
                connection,
                dataset,
                scope,
                id,
                document,
                bytes,
                owners
            );
            var submission = new Submission(key, supplied, suppliedDigest);
            insert(
                connection,
                id,
                account,
                actor,
                datasetId,
                reviewed(id, account, actor, submission, scope, validation)
            );
            if (document.importMode() == VclImportMode.STAGED_REPLACE && validation.approvable()) {
                reserveStage(connection, dataset, id, validation.rows().get(0));
            }
            return NativeImportJobs.view(connection, account, actor, datasetId, id);
        });
    }

    private static UUID existing(
        Connection connection,
        UUID account,
        UUID actor,
        String key,
        String suppliedDigest
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT id,actor_id,document_digest FROM cfg_import_job WHERE account_id=? AND idempotency_key=?"
            )
        ) {
            query.setObject(1, account);
            query.setString(2, key);
            try (var rows = query.executeQuery()) {
                if (rows.next()) {
                    require(
                        actor.equals(rows.getObject("actor_id", UUID.class)) &&
                            suppliedDigest.equals(rows.getString("document_digest")),
                        "IDEMPOTENCY_KEY_REUSED"
                    );
                    return rows.getObject("id", UUID.class);
                }
            }
        }
        return null;
    }

    private NativeImportSaved reviewed(
        UUID id,
        UUID account,
        UUID actor,
        Submission submission,
        String scope,
        NativeImportPlans.Validation validation
    ) {
        String plan = VclCanonical.encode(validation.rows());
        require(
            plan.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <=
                NativeImportPlans.MAX_PLAN_BYTES,
            "LIMIT_EXCEEDED"
        );
        String planDigest = VclCanonical.sha256(plan);
        Instant expires = clock
            .instant()
            .plus(REVIEW_TTL)
            .truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        String review = NativeImportIntegrity.digest(
            id,
            account,
            actor,
            new NativeImportIntegrity.Reviewed(
                submission.digest(),
                scope,
                planDigest,
                expires,
                validation.total(),
                validation.valid(),
                VclCanonical.encode(validation.errors())
            )
        );
        return new NativeImportSaved(
            submission.key(),
            scope,
            submission.digest(),
            submission.canonical(),
            review,
            plan,
            planDigest,
            validation.approvable()
                ? NativeImportReviewState.PREPARED
                : NativeImportReviewState.REJECTED,
            VclCanonical.encode(validation.errors()),
            null,
            expires,
            validation.total(),
            validation.valid()
        );
    }

    private static void insert(
        Connection connection,
        UUID id,
        UUID account,
        UUID actor,
        UUID datasetId,
        NativeImportSaved job
    ) throws SQLException {
        JdbcNativeDatasetCatalog.execute(
            connection,
            """
            INSERT INTO cfg_import_job(id,account_id,actor_id,dataset_id,idempotency_key,scope_digest,document_digest,
            canonical_document,review_digest,canonical_plan,plan_digest,total_rows,valid_rows,errors_json,status,expires_at)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,
            id,
            account,
            actor,
            datasetId,
            job.idempotencyKey(),
            job.scopeDigest(),
            job.documentDigest(),
            job.canonicalDocument(),
            job.reviewDigest(),
            job.canonicalPlan(),
            job.planDigest(),
            job.totalRows(),
            job.validRows(),
            job.errorsJson(),
            job.status().name(),
            time(job.expiresAt())
        );
    }

    private static void reserveStage(
        Connection connection,
        NativeDataset dataset,
        UUID id,
        JsonNode stage
    ) throws SQLException {
        JdbcNativeDatasetCatalog.execute(
            connection,
            """
            INSERT INTO cfg_native_generation(dataset_id,generation,physical_id,account_id,schema_revision,import_job_id,status)
            VALUES(?,?,?,?,?,?,?)
            """,
            dataset.schema().id(),
            UUID.fromString(stage.path("generation").asText()),
            UUID.fromString(stage.path("physicalId").asText()),
            dataset.accountId(),
            dataset.schema().revision(),
            id,
            NativeGenerationStatus.PROVISIONING.name()
        );
    }

    @Override
    public NativeImport inspect(UUID account, UUID actor, UUID dataset, UUID id) {
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) ->
            NativeImportJobs.view(connection, account, actor, dataset, id)
        );
    }

    @Override
    public NativeImport apply(
        UUID account,
        UUID actor,
        UUID datasetId,
        UUID id,
        String digest,
        String key
    ) {
        key(key);
        NativeImportStages.provision(source, clock, account, actor, datasetId, id, digest, key);
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            var saved = NativeImportJobs.job(connection, account, actor, datasetId, id);
            NativeImportIntegrity.verify(id, account, actor, saved);
            require(saved.reviewDigest().equals(digest), "REVIEW_CONFLICT");
            require(saved.idempotencyKey().equals(key), "IDEMPOTENCY_KEY_REUSED");
            if (NativeImportChunks.progress(connection, id) != null) return NativeImportJobs.view(
                connection,
                account,
                actor,
                datasetId,
                id
            );
            if (saved.status() == NativeImportReviewState.SUCCEEDED) return NativeImportJobs.view(
                connection,
                account,
                actor,
                datasetId,
                id
            );
            com.voltcanary.device.configurable.domain.NativeImportPolicy.requireApplicable(
                saved,
                clock.instant(),
                scope
            );
            String canonical = saved.canonicalDocument(),
                plan = saved.canonicalPlan();
            require(
                VclCanonical.sha256(canonical).equals(saved.documentDigest()) &&
                    VclCanonical.sha256(plan).equals(saved.planDigest()),
                "IMPORT_INTEGRITY"
            );
            var document = PARSER.parse(canonical);
            var spec = document.spec();
            var dataset = NativeRowTransactions.head(
                connection,
                account,
                datasetId,
                spec.at("/target/schemaRevision").longValue()
            );
            com.voltcanary.device.configurable.domain.NativeImportPolicy.requireCurrentTarget(
                dataset,
                spec
            );
            var rows = NativeImportPlans.decode(plan);
            require(!NativeImportPlans.incomplete(rows), "REVIEW_STATE_CONFLICT");
            if (document.importMode() == VclImportMode.CHUNKED_UPSERT) {
                NativeImportChunks.start(connection, dataset, actor, id);
                return NativeImportJobs.view(connection, account, actor, datasetId, id);
            }
            NativeImportPlans.recheck(connection, dataset, scope, rows);
            if (document.importMode() == VclImportMode.STAGED_REPLACE) {
                NativeImportStages.cutover(connection, dataset, id, rows);
                return NativeImportJobs.view(connection, account, actor, datasetId, id);
            }
            commit(connection, dataset, id, applyRows(connection, dataset, id, rows));
            return NativeImportJobs.view(connection, account, actor, datasetId, id);
        });
    }

    private static ObjectNode applyRows(
        Connection connection,
        NativeDataset dataset,
        UUID id,
        JsonNode rows
    ) throws SQLException {
        var result = JsonNodeFactory.instance
            .objectNode()
            .put("jobId", id.toString())
            .put("datasetId", dataset.schema().id().toString())
            .put("generation", dataset.generation().toString());
        var receipts = result.putArray("rows");
        for (var row : rows) {
            if (!row.has("document")) continue;
            var mutation = PARSER.parse(row.path("document").asText());
            var rowSpec = mutation.spec();
            if (row.has("matchedRowVersion")) {
                ((ObjectNode) rowSpec)
                    .put("operation", VclMutationOperation.UPDATE.name())
                    .set("expectedRowVersion", row.path("matchedRowVersion"));
            }
            var changed = NativeRowDml.mutate(
                connection,
                dataset,
                rowSpec,
                UUID.fromString(row.path("recordId").asText()),
                false
            );
            receipts
                .addObject()
                .put("recordId", changed.recordId().toString())
                .put("recordVersion", Long.toString(changed.recordVersion()));
        }
        return result;
    }

    private static void commit(
        Connection connection,
        NativeDataset dataset,
        UUID id,
        ObjectNode result
    ) throws SQLException {
        // A batch has one head version, irrespective of how many row mutations it contains.
        NativeRowDml.advanceHead(connection, dataset);
        long next = dataset.dataVersion() + 1;
        result.put("dataVersion", next);
        String receipt = VclCanonical.encode(result);
        JdbcNativeDatasetCatalog.execute(
            connection,
            "UPDATE cfg_import_job SET status=?,result_json=? WHERE id=?",
            NativeImportReviewState.SUCCEEDED.name(),
            receipt,
            id
        );
        JdbcNativeDatasetCatalog.execute(
            connection,
            "INSERT INTO cfg_outbox(id,account_id,aggregate_id,event_type,payload_json) VALUES(?,?,?,'NATIVE_ROWS_IMPORTED',?)",
            id,
            dataset.accountId(),
            dataset.schema().id(),
            receipt
        );
    }

    @Override
    public NativeImport inspectJob(UUID account, UUID actor, UUID id) {
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) ->
            NativeImportJobs.view(
                connection,
                account,
                actor,
                NativeImportJobs.jobDataset(connection, account, actor, id),
                id
            )
        );
    }

    @Override
    public NativeImport advance(UUID account, UUID actor, UUID id, long expectedRevision) {
        NativeImportChunks.advance(source, clock, account, actor, id, expectedRevision);
        return inspectJob(account, actor, id);
    }

    @Override
    public NativeImport cancel(UUID account, UUID actor, UUID id) {
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            UUID dataset = NativeImportJobs.jobDataset(connection, account, actor, id);
            var saved = NativeImportJobs.job(connection, account, actor, dataset, id);
            NativeImportIntegrity.verify(id, account, actor, saved);
            if (saved.status() == NativeImportReviewState.SUCCEEDED) return NativeImportJobs.view(
                connection,
                account,
                actor,
                dataset,
                id
            );
            JdbcNativeDatasetCatalog.execute(
                connection,
                "UPDATE cfg_import_progress SET status=?,revision=revision+?,outcome_code=?,updated_at=CURRENT_TIMESTAMP WHERE job_id=? AND status IN (?,?,?)",
                NativeImportProgressState.CANCELLED.name(),
                NativeImportLimits.PROGRESS_REVISION_STEP,
                NativeImportLimits.CANCELLED_BY_ACTOR,
                id,
                NativeImportProgressState.RUNNING.name(),
                NativeImportProgressState.PARTIAL.name(),
                NativeImportProgressState.FAILED.name()
            );
            JdbcNativeDatasetCatalog.execute(
                connection,
                "UPDATE cfg_import_job SET status=? WHERE id=? AND status=?",
                NativeImportReviewState.CANCELLED.name(),
                id,
                NativeImportReviewState.PREPARED.name()
            );
            return NativeImportJobs.view(connection, account, actor, dataset, id);
        });
    }

    @Override
    public com.fasterxml.jackson.databind.JsonNode chunks(
        UUID account,
        UUID actor,
        UUID id,
        int afterChunk,
        int limit
    ) {
        require(
            afterChunk >= NativeImportLimits.BEFORE_FIRST_CHUNK &&
                afterChunk <= NativeImportLimits.MAX_CHUNKED_ROWS &&
                limit >= 1 &&
                limit <= NativeImportLimits.MAX_CHUNK_PAGE_SIZE,
            "QUERY_LIMIT"
        );
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            UUID dataset = NativeImportJobs.jobDataset(connection, account, actor, id);
            var saved = NativeImportJobs.job(connection, account, actor, dataset, id);
            NativeImportIntegrity.verify(id, account, actor, saved);
            var response = JsonNodeFactory.instance.objectNode().put("jobId", id.toString());
            var chunks = response.putArray("chunks");
            int next = afterChunk;
            boolean more = false;
            try (
                var query = connection.prepareStatement(
                    "SELECT chunk_index,payload_digest,result_json FROM cfg_import_chunk WHERE job_id=? AND chunk_index>? ORDER BY chunk_index LIMIT ?"
                )
            ) {
                query.setObject(1, id);
                query.setInt(2, afterChunk);
                query.setInt(3, limit + 1);
                try (var rows = query.executeQuery()) {
                    while (rows.next()) {
                        if (chunks.size() == limit) {
                            more = true;
                            break;
                        }
                        String bytes = rows.getString("result_json");
                        require(
                            VclCanonical.sha256(bytes).equals(rows.getString("payload_digest")),
                            "IMPORT_INTEGRITY"
                        );
                        chunks.add(NativeImportChunks.result(bytes));
                        next = rows.getInt("chunk_index");
                    }
                }
            }
            return response.put("nextAfter", next).put("hasMore", more);
        });
    }

    private static VclMetadata metadata(
        NativeDataset dataset,
        String scope,
        UUID artifact,
        String hash,
        java.util.Map<UUID, NativeDataset> owners
    ) {
        return new VclMetadata() {
            public String accessScopeDigest() {
                return scope;
            }

            public Optional<Snapshot> dataset(UUID id, long revision) {
                var owner = id.equals(dataset.schema().id()) ? dataset : owners.get(id);
                return owner != null && revision == owner.schema().revision()
                    ? Optional.of(new Snapshot(id, revision, owner.metadata()))
                    : Optional.empty();
            }

            public Optional<Snapshot> binding(UUID id, long revision) {
                return Optional.empty();
            }

            public boolean permits(Resource resource, UUID id) {
                return false;
            }

            public Optional<String> artifactSha256(UUID id) {
                return artifact.equals(id) ? Optional.of(hash) : Optional.empty();
            }
        };
    }

    private static OffsetDateTime time(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static void key(String key) {
        require(
            key != null &&
                !key.isBlank() &&
                key.codePointCount(0, key.length()) <= 160 &&
                key.indexOf('\0') < 0,
            "IDEMPOTENCY_KEY_INVALID"
        );
    }

    private static void require(boolean condition, String code) {
        if (!condition) throw new VclException(code, "");
    }
}

package com.voltcanary.device.configurable.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.business.nativeops.NativeReviewStatus;
import com.voltcanary.device.configurable.domain.NativeDataset;
import com.voltcanary.device.configurable.domain.NativeGenerationStatus;
import com.voltcanary.device.configurable.domain.NativeSchema;
import com.voltcanary.device.configurable.domain.NativeSchemaDataMode;
import com.voltcanary.device.configurable.domain.NativeSchemaMigrationReview;
import com.voltcanary.device.configurable.port.NativeMigrationDependencies;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;

/** Journaled DDL and a single fenced schema/generation/receipt/outbox cutover. */
final class NativeSchemaMigrationStages {

    private record Stage(
        NativeDataset previous,
        NativeDataset next,
        JsonNode plan,
        NativeSchemaMigrationReview saved
    ) {}

    /** The review revision, digest and key that the user confirmed. */
    private record Confirmation(long revision, String digest, String key) {}

    private final DataSource source;
    private final Clock clock;
    private final NativeMigrationDependencies dependencies;

    NativeSchemaMigrationStages(
        DataSource source,
        Clock clock,
        NativeMigrationDependencies dependencies
    ) {
        this.source = source;
        this.clock = clock;
        this.dependencies = dependencies;
    }

    JsonNode apply(
        UUID account,
        UUID actor,
        UUID dataset,
        UUID review,
        long revision,
        String digest,
        String key
    ) {
        var confirmation = new Confirmation(revision, digest, key);
        var initial = NativeRowUnitOfWork.run(source, account, actor, (connection, scope) ->
            confirmed(connection, account, actor, dataset, review, confirmation)
        );
        if (initial.status() == NativeReviewStatus.SUCCEEDED) {
            return NativeSchemaMigrationReviews.view(initial);
        }
        var owners = dependencies.inspect(
            account,
            actor,
            dataset,
            initial.expectedSchemaRevision()
        );
        var prepared = NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            var saved = confirmed(connection, account, actor, dataset, review, confirmation);
            if (saved.status() == NativeReviewStatus.SUCCEEDED) {
                return null;
            }
            var stage = check(connection, account, dataset, saved, scope, owners);
            reserve(connection, stage);
            return stage;
        });
        if (prepared == null) {
            return inspect(account, actor, dataset, review);
        }
        // Creating only the reserved shadow is recoverable even on databases whose DDL auto-commits.
        // A READY shadow is verified, never recreated or repaired.
        boolean ddl = NativeRowUnitOfWork.run(
            source,
            account,
            actor,
            (connection, scope) ->
                journal(connection, prepared) == NativeGenerationStatus.PROVISIONING
        );
        if (ddl) {
            createShadow(prepared.next());
        }
        NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            var saved = confirmed(connection, account, actor, dataset, review, confirmation);
            if (saved.status() == NativeReviewStatus.SUCCEEDED) {
                return null;
            }
            fill(connection, check(connection, account, dataset, saved, scope, owners));
            return null;
        });
        // Owner observations are renewed after provisioning; no database locks span these requests.
        var freshOwners = dependencies.inspect(
            account,
            actor,
            dataset,
            initial.expectedSchemaRevision()
        );
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            var saved = confirmed(connection, account, actor, dataset, review, confirmation);
            if (saved.status() == NativeReviewStatus.SUCCEEDED) {
                return NativeSchemaMigrationReviews.view(saved);
            }
            var stage = check(connection, account, dataset, saved, scope, freshOwners);
            require(
                journal(connection, stage) == NativeGenerationStatus.READY,
                "STAGE_STATE_CONFLICT"
            );
            NativeStageRows.verify(connection, stage.next(), stage.plan());
            NativeSchemaMigrationReviews.usable(saved, scope, clock.instant());
            NativeSchemaCutover.apply(connection, stage.previous(), stage.next(), stage.saved());
            return NativeSchemaMigrationReviews.view(
                NativeSchemaMigrationReviews.load(connection, account, actor, dataset, review)
            );
        });
    }

    private static void reserve(Connection connection, Stage stage) throws SQLException {
        NativeGenerationStatus status = journal(connection, stage);
        if (status == null) {
            JdbcNativeDatasetCatalog.execute(
                connection,
                """
                INSERT INTO cfg_native_generation(dataset_id,generation,physical_id,account_id,schema_revision,migration_review_id,status)
                VALUES(?,?,?,?,?,?,?)
                """,
                stage.next().schema().id(),
                stage.next().generation(),
                stage.next().physicalId(),
                stage.next().accountId(),
                stage.next().schema().revision(),
                stage.saved().id(),
                NativeGenerationStatus.PROVISIONING.name()
            );
        } else {
            require(
                List.of(NativeGenerationStatus.PROVISIONING, NativeGenerationStatus.READY).contains(
                    status
                ),
                "STAGE_STATE_CONFLICT"
            );
            if (status == NativeGenerationStatus.READY) {
                NativeStageRows.verify(connection, stage.next(), stage.plan());
            }
        }
        JdbcNativeDatasetCatalog.execute(
            connection,
            "UPDATE cfg_native_schema_migration SET status=? WHERE id=?",
            NativeReviewStatus.APPLYING.name(),
            stage.saved().id()
        );
    }

    private void createShadow(NativeDataset next) {
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(true);
            var layout = new NativeSqlLayout(next);
            JdbcNativeDatasetCatalog.execute(connection, layout.createTable());
            if (next.schema().history()) {
                JdbcNativeDatasetCatalog.execute(connection, layout.createHistory());
            }
            for (var index : layout.indexes()) {
                JdbcNativeDatasetCatalog.execute(connection, layout.createIndex(index));
            }
            NativeCatalogReadiness.verify(connection, layout);
        } catch (SQLException unavailable) {
            throw NativeRowTransactions.failure(unavailable);
        }
    }

    private static void fill(Connection connection, Stage stage) throws SQLException {
        NativeGenerationStatus status = journal(connection, stage);
        if (status == NativeGenerationStatus.READY) {
            NativeStageRows.verify(connection, stage.next(), stage.plan());
        } else {
            require(status == NativeGenerationStatus.PROVISIONING, "STAGE_STATE_CONFLICT");
            NativeStageRows.populate(connection, stage.next(), stage.plan());
            NativeStageRows.verify(connection, stage.next(), stage.plan());
            JdbcNativeDatasetCatalog.execute(
                connection,
                "UPDATE cfg_native_generation SET status=? WHERE dataset_id=? AND generation=? AND migration_review_id=?",
                NativeGenerationStatus.READY.name(),
                stage.next().schema().id(),
                stage.next().generation(),
                stage.saved().id()
            );
        }
    }

    private static NativeSchemaMigrationReview confirmed(
        Connection connection,
        UUID account,
        UUID actor,
        UUID dataset,
        UUID review,
        Confirmation confirmation
    ) throws SQLException {
        var saved = NativeSchemaMigrationReviews.load(connection, account, actor, dataset, review);
        requireConfirmed(saved, confirmation);
        return saved;
    }

    private JsonNode inspect(UUID account, UUID actor, UUID dataset, UUID review) {
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) ->
            NativeSchemaMigrationReviews.view(
                NativeSchemaMigrationReviews.load(connection, account, actor, dataset, review)
            )
        );
    }

    private Stage check(
        Connection connection,
        UUID account,
        UUID dataset,
        NativeSchemaMigrationReview saved,
        String scope,
        JsonNode owners
    ) throws SQLException {
        require(
            List.of(
                NativeReviewStatus.PREPARED,
                NativeReviewStatus.APPLYING,
                NativeReviewStatus.UNKNOWN
            ).contains(saved.status()),
            "REVIEW_STATE_CONFLICT"
        );
        NativeSchemaMigrationReviews.verify(saved);
        NativeSchemaMigrationReviews.usable(saved, scope, clock.instant());
        var previous = NativeSchemaMigrationReviews.head(connection, account, dataset, saved);
        var request = NativeImportPlans.payload(saved.canonicalRequest(), false);
        var nextSchema = NativeSchema.compileRevision(
            request.path("schema").toString(),
            JdbcNativeDatasetCatalog.emptyMetadata(account)
        );
        var next = new NativeDataset(
            account,
            saved.newGeneration(),
            previous.dataVersion() + 1,
            previous.recordIdFieldId(),
            nextSchema,
            saved.physicalId()
        );
        var plan = NativeImportPlans.decode(saved.canonicalPlan());
        requireSamePlan(plan, previous, nextSchema);
        requireSameImpact(connection, previous, nextSchema, owners, saved);
        requireSameRows(connection, previous, next, scope, plan);
        if (NativeSchemaMigrationReviews.mode(request) == NativeSchemaDataMode.RESET) {
            resetReferences(connection, previous);
        }
        return new Stage(previous, next, plan, saved);
    }

    private static void requireSamePlan(
        JsonNode plan,
        NativeDataset previous,
        NativeSchema nextSchema
    ) {
        require(
            !plan.isEmpty() &&
                plan
                    .get(NativeSchemaMigrationLimits.PLAN_HEADER_INDEX)
                    .path("profile")
                    .asText()
                    .equals(NativeSchemaMigrationLimits.PLAN_PROFILE) &&
                plan
                    .get(NativeSchemaMigrationLimits.PLAN_HEADER_INDEX)
                    .path("targetSchemaDigest")
                    .asText()
                    .equals(nextSchema.digest()) &&
                plan
                    .get(NativeSchemaMigrationLimits.PLAN_HEADER_INDEX)
                    .path("sourceSchemaDigest")
                    .asText()
                    .equals(previous.schema().digest()),
            "MIGRATION_INTEGRITY"
        );
    }

    private void requireSameImpact(
        Connection connection,
        NativeDataset previous,
        NativeSchema nextSchema,
        JsonNode owners,
        NativeSchemaMigrationReview saved
    ) throws SQLException {
        var reviewedImpact = NativeImportPlans.payload(saved.impactJson(), false);
        var currentImpact = (ObjectNode) NativeMigrationImpact.inspect(
            connection,
            previous,
            nextSchema,
            owners,
            clock.instant()
        );
        for (String field : List.of("sourceRows", "validRows", "dataMode", "errors")) {
            currentImpact.set(field, reviewedImpact.path(field));
        }
        require(
            !currentImpact.path("blocked").asBoolean() &&
                VclCanonical.encode(currentImpact).equals(saved.impactJson()),
            "VALIDATION_STALE"
        );
    }

    /** Every planned row must compile to the reviewed document against the current sources. */
    private static void requireSameRows(
        Connection connection,
        NativeDataset previous,
        NativeDataset next,
        String scope,
        JsonNode plan
    ) throws SQLException {
        var references = NativeImportReferences.recheck(connection, previous, plan);
        var validationTarget = new NativeDataset(
            next.accountId(),
            next.generation(),
            next.dataVersion(),
            next.recordIdFieldId(),
            next.schema(),
            previous.physicalId()
        );
        for (var row : plan) {
            if (!row.has("document")) {
                continue;
            }
            String canonical = NativeMutationValidation.compile(
                connection,
                validationTarget,
                scope,
                NativeMutationValidation.PARSER.parse(row.path("document").asText()),
                UUID.fromString(row.path("recordId").asText()),
                references
            );
            require(canonical.equals(row.path("document").asText()), "MIGRATION_INTEGRITY");
        }
    }

    private static void resetReferences(
        Connection connection,
        NativeDataset previous
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT record_id FROM " +
                    NativeSqlLayout.identifier(new NativeSqlLayout(previous).table()) +
                    " ORDER BY record_id LIMIT ?"
            )
        ) {
            var batch = new HashSet<UUID>();
            int count = 0;
            query.setInt(1, NativeSchemaMigrationLimits.SCAN_ROW_LIMIT);
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    require(++count <= NativeSchemaMigrationLimits.MAX_ROWS, "MIGRATION_ROW_LIMIT");
                    batch.add(rows.getObject(1, UUID.class));
                    if (batch.size() == NativeSchemaMigrationLimits.REFERENCE_BATCH_ROWS) {
                        NativeReferenceGuards.replacing(connection, previous, batch);
                        batch.clear();
                    }
                }
            }
            NativeReferenceGuards.replacing(connection, previous, batch);
        }
    }

    private static void requireConfirmed(
        NativeSchemaMigrationReview saved,
        Confirmation confirmation
    ) {
        require(
            confirmation.revision() == NativeSchemaMigrationLimits.PREPARED_REVIEW_REVISION &&
                confirmation.revision() == saved.revision() &&
                confirmation.digest() != null &&
                confirmation.digest().equals(saved.reviewDigest()),
            "REVIEW_CONFLICT"
        );
        require(
            confirmation.key() != null && confirmation.key().equals(saved.reservationKey()),
            "IDEMPOTENCY_KEY_REUSED"
        );
        NativeSchemaMigrationReviews.verify(saved);
    }

    private static NativeGenerationStatus journal(
        Connection connection,
        Stage stage
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                """
                SELECT physical_id,schema_revision,status,migration_review_id FROM cfg_native_generation
                WHERE dataset_id=? AND generation=? AND account_id=? FOR UPDATE
                """
            )
        ) {
            query.setObject(1, stage.next().schema().id());
            query.setObject(2, stage.next().generation());
            query.setObject(3, stage.next().accountId());
            try (var row = query.executeQuery()) {
                if (!row.next()) {
                    return null;
                }
                require(
                    row.getObject(1, UUID.class).equals(stage.next().physicalId()) &&
                        row.getLong(2) == stage.next().schema().revision() &&
                        stage.saved().id().equals(row.getObject(4, UUID.class)),
                    "STAGE_INTEGRITY"
                );
                return NativeGenerationStatus.valueOf(row.getString(3));
            }
        }
    }

    private static void require(boolean condition, String code) {
        if (!condition) {
            throw new VclException(code, "");
        }
    }
}

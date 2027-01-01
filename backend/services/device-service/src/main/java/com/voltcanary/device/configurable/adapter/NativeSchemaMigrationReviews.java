package com.voltcanary.device.configurable.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.business.nativeops.NativeFieldReservationLimits;
import com.voltcanary.common.business.nativeops.NativeReviewStatus;
import com.voltcanary.common.events.JsonIntegerRange;
import com.voltcanary.device.configurable.domain.NativeDataset;
import com.voltcanary.device.configurable.domain.NativeFailureCodes;
import com.voltcanary.device.configurable.domain.NativeReviewLimits;
import com.voltcanary.device.configurable.domain.NativeSchema;
import com.voltcanary.device.configurable.domain.NativeSchemaDataMode;
import com.voltcanary.device.configurable.domain.NativeSchemaMapping;
import com.voltcanary.device.configurable.domain.NativeSchemaMigrationReview;
import com.voltcanary.device.configurable.port.NativeMigrationDependencies;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclMetadata;
import com.voltcanary.vcl.VclReferenceTarget;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;

/** Durable reservations and immutable reviews. Shadow provisioning/cutover are separate effects. */
final class NativeSchemaMigrationReviews {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final String REVIEW_REJECTED = "MIGRATION_REVIEW_REJECTED";
    private final DataSource source;
    private final Clock clock;
    private final NativeMigrationDependencies dependencies;

    NativeSchemaMigrationReviews(
        DataSource source,
        Clock clock,
        NativeMigrationDependencies dependencies
    ) {
        this.source = source;
        this.clock = clock;
        this.dependencies = dependencies;
    }

    JsonNode reserve(UUID account, UUID actor, UUID dataset, String key, List<String> fieldKeys) {
        requireReservation(key, fieldKeys);
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            UUID existing = reserved(connection, account, actor, dataset, key, fieldKeys);
            if (existing != null) {
                return view(load(connection, account, actor, dataset, existing));
            }
            var current = NativeRowTransactions.head(
                connection,
                account,
                dataset,
                NativeRowTransactions.CURRENT_SCHEMA_REVISION
            );
            require(
                current.schema().revision() < JsonIntegerRange.MAX_SAFE_INTEGER &&
                    current.dataVersion() < JsonIntegerRange.MAX_SAFE_INTEGER,
                "DATA_VERSION_LIMIT"
            );
            requireCapacity(connection, account);
            var fields = JSON.arrayNode();
            fieldKeys.forEach(field ->
                fields.addObject().put("key", field).put("id", UUID.randomUUID().toString())
            );
            UUID id = UUID.randomUUID();
            JdbcNativeDatasetCatalog.execute(
                connection,
                """
                INSERT INTO cfg_native_schema_migration(id,account_id,actor_id,dataset_id,reservation_key,reserved_fields_json,
                    new_generation,physical_id,receipt_id,status,revision,scope_digest,expected_schema_revision,
                    expected_generation,expected_data_version,expires_at)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,
                id,
                account,
                actor,
                dataset,
                key,
                VclCanonical.encode(fields),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                NativeReviewStatus.RESERVED.name(),
                NativeReviewLimits.INITIAL_REVISION,
                scope,
                current.schema().revision(),
                current.generation(),
                current.dataVersion(),
                clock.instant().plus(NativeReviewLimits.TTL).atOffset(ZoneOffset.UTC)
            );
            return view(load(connection, account, actor, dataset, id));
        });
    }

    private static void requireReservation(String key, List<String> fieldKeys) {
        require(
            key != null &&
                !key.isBlank() &&
                key.length() <= NativeSchemaMigrationLimits.MAX_IDEMPOTENCY_KEY_CHARACTERS &&
                key.indexOf('\0') < 0,
            "IDEMPOTENCY_KEY_INVALID"
        );
        require(
            fieldKeys != null &&
                fieldKeys.size() <= NativeFieldReservationLimits.MAX_FIELDS &&
                new HashSet<>(fieldKeys).size() == fieldKeys.size() &&
                fieldKeys
                    .stream()
                    .allMatch(
                        value -> value != null && value.matches("[A-Za-z][A-Za-z0-9_]{0,63}")
                    ),
            "FIELD_KEYS_INVALID"
        );
    }

    private static UUID reserved(
        Connection connection,
        UUID account,
        UUID actor,
        UUID dataset,
        String key,
        List<String> fieldKeys
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT id,actor_id,dataset_id,reserved_fields_json FROM cfg_native_schema_migration WHERE account_id=? AND reservation_key=?"
            )
        ) {
            query.setObject(1, account);
            query.setString(2, key);
            try (var row = query.executeQuery()) {
                if (row.next()) {
                    require(
                        row.getObject(2, UUID.class).equals(actor) &&
                            row.getObject(3, UUID.class).equals(dataset),
                        "IDEMPOTENCY_KEY_REUSED"
                    );
                    var previous = NativeMutationValidation.PARSER.readJson(
                        row.getString(4).getBytes(StandardCharsets.UTF_8)
                    );
                    var keys = new ArrayList<String>();
                    previous.forEach(field -> keys.add(field.path("key").asText()));
                    require(keys.equals(fieldKeys), "IDEMPOTENCY_KEY_REUSED");
                    return row.getObject(1, UUID.class);
                }
            }
        }
        return null;
    }

    private void requireCapacity(Connection connection, UUID account) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT COUNT(*) FROM cfg_native_schema_migration WHERE account_id=? AND expires_at>? AND status IN (?,?,?,?)"
            )
        ) {
            query.setObject(1, account);
            query.setObject(2, clock.instant().atOffset(ZoneOffset.UTC));
            query.setString(3, NativeReviewStatus.RESERVED.name());
            query.setString(4, NativeReviewStatus.PREPARED.name());
            query.setString(5, NativeReviewStatus.APPLYING.name());
            query.setString(6, NativeReviewStatus.UNKNOWN.name());
            try (var row = query.executeQuery()) {
                row.next();
                require(
                    row.getLong(1) < NativeReviewLimits.MAX_ACTIVE_SCHEMA_MIGRATION_REVIEWS,
                    "REVIEW_QUOTA"
                );
            }
        }
    }

    JsonNode prepare(UUID account, UUID actor, UUID dataset, UUID review, JsonNode request) {
        requirePreparation(request);
        NativeSchemaDataMode dataMode = mode(request);
        String canonicalRequest = VclCanonical.encode(request);
        require(
            canonicalRequest.getBytes(StandardCharsets.UTF_8).length <=
                NativeSchemaMigrationLimits.MAX_REQUEST_BYTES,
            NativeFailureCodes.MIGRATION_PLAN_LIMIT
        );
        var savedHead = NativeRowUnitOfWork.run(source, account, actor, (connection, scope) ->
            load(connection, account, actor, dataset, review)
        );
        if (!(savedHead.status() == NativeReviewStatus.RESERVED)) {
            require(
                VclCanonical.sha256(canonicalRequest).equals(savedHead.requestDigest()),
                "REVIEW_CONFLICT"
            );
            return view(savedHead);
        }
        var owners = dependencies.inspect(
            account,
            actor,
            dataset,
            savedHead.expectedSchemaRevision()
        );
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            var saved = load(connection, account, actor, dataset, review);
            if (!(saved.status() == NativeReviewStatus.RESERVED)) {
                require(
                    VclCanonical.sha256(canonicalRequest).equals(saved.requestDigest()),
                    "REVIEW_CONFLICT"
                );
                return view(saved);
            }
            usable(saved, scope, clock.instant());
            var previous = head(connection, account, dataset, saved);
            NativeSchema next = null;
            NativeSchemaMigrationPlans.Validation validation;
            if (dataMode == NativeSchemaDataMode.ARCHIVE) {
                validation = archive(request);
            } else {
                next = nextSchema(connection, request, previous);
                validation = migrate(connection, scope, saved, previous, next, request);
            }
            var impact = (ObjectNode) NativeMigrationImpact.inspect(
                connection,
                previous,
                next,
                owners,
                clock.instant()
            );
            seal(connection, review, canonicalRequest, dataMode, validation, impact);
            var prepared = load(connection, account, actor, dataset, review);
            JdbcNativeDatasetCatalog.execute(
                connection,
                "UPDATE cfg_native_schema_migration SET review_digest=? WHERE id=?",
                digest(prepared),
                review
            );
            return view(load(connection, account, actor, dataset, review));
        });
    }

    private static void requirePreparation(JsonNode request) {
        require(
            request != null &&
                request.isObject() &&
                request.size() == NativeSchemaMigrationLimits.PREPARATION_FIELD_COUNT &&
                request.has("schema") &&
                request.has("mappings") &&
                request.has("dataMode") &&
                request.path("dataMode").isTextual(),
            "REQUEST_FIELDS_INVALID"
        );
    }

    private static NativeSchemaMigrationPlans.Validation archive(JsonNode request) {
        require(
            request.path("schema").isNull() &&
                request.path("mappings").isArray() &&
                request.path("mappings").isEmpty(),
            "REQUEST_FIELDS_INVALID"
        );
        var archive = JSON.arrayNode();
        archive.addObject().put("profile", NativeSchemaMigrationLimits.ARCHIVE_PROFILE);
        return new NativeSchemaMigrationPlans.Validation(archive, JSON.arrayNode(), 0, 0);
    }

    private static NativeSchema nextSchema(
        Connection connection,
        JsonNode request,
        NativeDataset previous
    ) throws SQLException {
        var next = NativeSchema.compileRevision(
            request.path("schema").toString(),
            JdbcNativeDatasetCatalog.emptyMetadata(previous.accountId())
        );
        require(
            next
                .fields()
                .stream()
                .noneMatch(field ->
                    field.path("id").asText().equals(previous.recordIdFieldId().toString())
                ),
            "FIELD_SCOPE_COLLISION"
        );
        for (var field : next.fields()) {
            if (
                next.type(UUID.fromString(field.path("id").asText())).referenceTarget() instanceof
                    VclReferenceTarget.Dataset reference
            ) {
                UUID targetId = reference.datasetId();
                require(
                    targetId.equals(previous.schema().id()) ||
                        JdbcNativeDatasetCatalog.definition(
                            connection,
                            previous.accountId(),
                            targetId,
                            NativeRowTransactions.CURRENT_SCHEMA_REVISION,
                            true
                        ).isPresent(),
                    "REFERENCE_TARGET_UNAVAILABLE"
                );
            }
        }
        return next;
    }

    private static NativeSchemaMigrationPlans.Validation migrate(
        Connection connection,
        String scope,
        NativeSchemaMigrationReview saved,
        NativeDataset previous,
        NativeSchema next,
        JsonNode request
    ) throws SQLException {
        var ids = new HashSet<UUID>();
        NativeMutationValidation.PARSER.readJson(
            saved.reservedFieldsJson().getBytes(StandardCharsets.UTF_8)
        ).forEach(field -> ids.add(UUID.fromString(field.path("id").asText())));
        var mapping = NativeSchemaMapping.compile(
            previous.schema(),
            next,
            request.path("mappings"),
            ids,
            metadata(connection, previous, scope)
        );
        var target = new NativeDataset(
            previous.accountId(),
            saved.newGeneration(),
            previous.dataVersion() + 1,
            previous.recordIdFieldId(),
            next,
            saved.physicalId()
        );
        // Compile physical index restrictions before scanning any data or sealing a review.
        new NativeSqlLayout(target);
        return NativeSchemaMigrationPlans.prepare(
            connection,
            previous,
            target,
            scope,
            saved.id(),
            mapping,
            mode(request) == NativeSchemaDataMode.RESET
        );
    }

    private static void seal(
        Connection connection,
        UUID review,
        String canonicalRequest,
        NativeSchemaDataMode dataMode,
        NativeSchemaMigrationPlans.Validation validation,
        ObjectNode impact
    ) throws SQLException {
        impact
            .put("sourceRows", validation.totalRows())
            .put("validRows", validation.validRows())
            .put("dataMode", dataMode.name());
        impact.set("errors", validation.errors());
        String plan = VclCanonical.encode(validation.plan());
        require(
            plan.getBytes(StandardCharsets.UTF_8).length <= NativeImportPlans.MAX_PLAN_BYTES,
            NativeFailureCodes.MIGRATION_PLAN_LIMIT
        );
        String impactJson = VclCanonical.encode(impact);
        NativeReviewStatus status =
            validation.totalRows() == validation.validRows() && !impact.path("blocked").asBoolean()
                ? NativeReviewStatus.PREPARED
                : NativeReviewStatus.FAILED;
        JdbcNativeDatasetCatalog.execute(
            connection,
            """
            UPDATE cfg_native_schema_migration SET status=?,revision=?,canonical_request=?,request_digest=?,canonical_plan=?,plan_digest=?,
                impact_json=?,impact_digest=?,outcome_code=? WHERE id=? AND status=?
            """,
            status.name(),
            NativeSchemaMigrationLimits.PREPARED_REVIEW_REVISION,
            canonicalRequest,
            VclCanonical.sha256(canonicalRequest),
            plan,
            VclCanonical.sha256(plan),
            impactJson,
            VclCanonical.sha256(impactJson),
            status == NativeReviewStatus.PREPARED ? null : REVIEW_REJECTED,
            review,
            NativeReviewStatus.RESERVED.name()
        );
    }

    JsonNode inspect(UUID account, UUID actor, UUID dataset, UUID review) {
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) ->
            view(load(connection, account, actor, dataset, review))
        );
    }

    static NativeSchemaMigrationReview load(
        Connection connection,
        UUID account,
        UUID actor,
        UUID dataset,
        UUID id
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT * FROM cfg_native_schema_migration WHERE id=? AND account_id=? AND actor_id=? AND dataset_id=? FOR UPDATE"
            )
        ) {
            query.setObject(1, id);
            query.setObject(2, account);
            query.setObject(3, actor);
            query.setObject(4, dataset);
            try (var row = query.executeQuery()) {
                require(row.next(), "REVIEW_UNAVAILABLE");
                return new NativeSchemaMigrationReview(
                    row.getObject("id", UUID.class),
                    row.getObject("account_id", UUID.class),
                    row.getObject("actor_id", UUID.class),
                    row.getObject("dataset_id", UUID.class),
                    row.getString("reservation_key"),
                    row.getString("reserved_fields_json"),
                    row.getObject("new_generation", UUID.class),
                    row.getObject("physical_id", UUID.class),
                    row.getObject("receipt_id", UUID.class),
                    NativeReviewStatus.valueOf(row.getString("status")),
                    row.getString("scope_digest"),
                    row.getObject("expected_generation", UUID.class),
                    row.getString("canonical_request"),
                    row.getString("canonical_plan"),
                    row.getString("request_digest"),
                    row.getString("plan_digest"),
                    row.getString("impact_json"),
                    row.getString("impact_digest"),
                    row.getString("review_digest"),
                    row.getString("outcome_code"),
                    row.getString("result_json"),
                    row.getLong("revision"),
                    row.getLong("expected_schema_revision"),
                    row.getLong("expected_data_version"),
                    row.getObject("expires_at", OffsetDateTime.class).toInstant()
                );
            }
        }
    }

    static JsonNode view(NativeSchemaMigrationReview saved) {
        if (saved.canonicalRequest() != null) {
            verify(saved);
        }
        var result = JSON.objectNode();
        result.put("id", saved.id().toString());
        result.put("datasetId", saved.datasetId().toString());
        result.put("status", saved.status().name());
        result.put("reviewRevision", saved.revision());
        result.put("reviewDigest", saved.reviewDigest());
        result.put("expiresAt", saved.expiresAt().toString());
        result.put("generation", saved.newGeneration().toString());
        result.put("receiptId", saved.receiptId().toString());
        result.put("outcomeCode", saved.outcomeCode());
        result.put("idempotencyKey", saved.reservationKey());
        result.set(
            "fields",
            NativeMutationValidation.PARSER.readJson(
                saved.reservedFieldsJson().getBytes(StandardCharsets.UTF_8)
            )
        );
        if (saved.impactJson() != null) {
            result.set("impact", NativeImportPlans.payload(saved.impactJson(), false));
        }
        if (saved.resultJson() != null) {
            var receipt = receipt(saved);
            require(VclCanonical.encode(receipt).equals(saved.resultJson()), "MIGRATION_INTEGRITY");
            result.set("receipt", receipt);
        }
        return result;
    }

    static JsonNode receipt(NativeSchemaMigrationReview saved) {
        var request = NativeImportPlans.payload(saved.canonicalRequest(), false);
        NativeSchemaDataMode dataMode = mode(request);
        var result = JSON.objectNode()
            .put("receiptId", saved.receiptId().toString())
            .put("reviewId", saved.id().toString())
            .put("datasetId", saved.datasetId().toString())
            .put("reviewDigest", saved.reviewDigest());
        if (dataMode == NativeSchemaDataMode.ARCHIVE) {
            result
                .put("status", "ARCHIVED")
                .put("schemaRevision", saved.expectedSchemaRevision())
                .put("generation", saved.expectedGeneration().toString())
                .put("dataVersion", saved.expectedDataVersion())
                .put("retainedData", true);
        } else {
            var plan = NativeImportPlans.decode(saved.canonicalPlan());
            result
                .put("schemaRevision", saved.expectedSchemaRevision() + 1)
                .put(
                    "schemaDigest",
                    plan
                        .get(NativeSchemaMigrationLimits.PLAN_HEADER_INDEX)
                        .path("targetSchemaDigest")
                        .asText()
                )
                .put("generation", saved.newGeneration().toString())
                .put("dataVersion", saved.expectedDataVersion() + 1)
                .put("previousSchemaRevision", saved.expectedSchemaRevision())
                .put("previousGeneration", saved.expectedGeneration().toString())
                .put("retainedPreviousGeneration", true)
                .put("rows", plan.size() - NativeSchemaMigrationLimits.PLAN_HEADER_ENTRIES)
                .put("reset", dataMode == NativeSchemaDataMode.RESET);
        }
        return result;
    }

    static String digest(NativeSchemaMigrationReview saved) {
        var envelope = JSON.objectNode().put(
            "profile",
            NativeSchemaMigrationLimits.REVIEW_DIGEST_PROFILE
        );
        envelope.put("id", saved.id().toString());
        envelope.put("account_id", saved.accountId().toString());
        envelope.put("actor_id", saved.actorId().toString());
        envelope.put("dataset_id", saved.datasetId().toString());
        envelope.put("reservation_key", saved.reservationKey());
        envelope.put("reserved_fields_json", saved.reservedFieldsJson());
        envelope.put("new_generation", saved.newGeneration().toString());
        envelope.put("physical_id", saved.physicalId().toString());
        envelope.put("receipt_id", saved.receiptId().toString());
        envelope.put("scope_digest", saved.scopeDigest());
        envelope.put("expected_generation", saved.expectedGeneration().toString());
        envelope.put("request_digest", saved.requestDigest());
        envelope.put("plan_digest", saved.planDigest());
        envelope.put("impact_digest", saved.impactDigest());
        envelope.put("expected_schema_revision", saved.expectedSchemaRevision());
        envelope.put("expected_data_version", saved.expectedDataVersion());
        envelope.put("expires_at", saved.expiresAt().toString());
        return VclCanonical.sha256(VclCanonical.encode(envelope));
    }

    static void verify(NativeSchemaMigrationReview saved) {
        require(
            saved.canonicalRequest() != null &&
                saved.canonicalPlan() != null &&
                saved.impactJson() != null &&
                VclCanonical.sha256(saved.canonicalRequest()).equals(saved.requestDigest()) &&
                VclCanonical.sha256(saved.canonicalPlan()).equals(saved.planDigest()) &&
                VclCanonical.sha256(saved.impactJson()).equals(saved.impactDigest()) &&
                digest(saved).equals(saved.reviewDigest()),
            "MIGRATION_INTEGRITY"
        );
    }

    static void usable(NativeSchemaMigrationReview saved, String scope, Instant now) {
        require(now.isBefore(saved.expiresAt()), "REVIEW_EXPIRED");
        require(scope.equals(saved.scopeDigest()), "ACCESS_SCOPE_CHANGED");
    }

    static NativeDataset head(
        Connection connection,
        UUID account,
        UUID dataset,
        NativeSchemaMigrationReview saved
    ) throws SQLException {
        var current = NativeRowTransactions.head(
            connection,
            account,
            dataset,
            saved.expectedSchemaRevision()
        );
        require(
            current.generation().equals(saved.expectedGeneration()) &&
                current.dataVersion() == saved.expectedDataVersion(),
            "VALIDATION_STALE"
        );
        return current;
    }

    private static VclMetadata metadata(
        Connection connection,
        NativeDataset current,
        String scope
    ) {
        return new VclMetadata() {
            public String accessScopeDigest() {
                return scope;
            }

            public Optional<Snapshot> dataset(UUID id, long revision) {
                try {
                    return JdbcNativeDatasetCatalog.definition(
                        connection,
                        current.accountId(),
                        id,
                        revision,
                        true
                    ).map(dataset -> new Snapshot(id, revision, dataset.metadata()));
                } catch (SQLException unavailable) {
                    throw new VclException("NATIVE_STORAGE_UNAVAILABLE", "");
                }
            }

            public Optional<Snapshot> binding(UUID id, long revision) {
                return Optional.empty();
            }

            public boolean permits(Resource kind, UUID id) {
                return false;
            }
        };
    }

    static NativeSchemaDataMode mode(JsonNode request) {
        var value = request.path("dataMode");
        require(value.isTextual(), "REQUEST_FIELDS_INVALID");
        try {
            return NativeSchemaDataMode.valueOf(value.textValue());
        } catch (IllegalArgumentException invalid) {
            throw new VclException("REQUEST_FIELDS_INVALID", "");
        }
    }

    private static void require(boolean condition, String code) {
        if (!condition) {
            throw new VclException(code, "");
        }
    }
}

package com.voltcanary.device.configurable.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.device.configurable.domain.NativeAccessEvent;
import com.voltcanary.device.configurable.domain.NativeAccessGrantStatus;
import com.voltcanary.device.configurable.domain.NativeAccessPolicy;
import com.voltcanary.device.configurable.domain.NativeAccessReviewStatus;
import com.voltcanary.device.configurable.domain.NativeDataset;
import com.voltcanary.device.configurable.port.NativeSharing;
import com.voltcanary.device.configurable.port.NativeWorkspaceIdentity;
import com.voltcanary.device.workspace.ResourceSubjectKind;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import lombok.RequiredArgsConstructor;

/** Reviewed owner consent for one immutable workspace/table/subject/field/row grant. */
@RequiredArgsConstructor
public final class JdbcNativeSharing implements NativeSharing {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private final DataSource source;
    private final Clock clock;
    private final NativeWorkspaceIdentity identity;

    @Override
    public JsonNode prepare(
        UUID account,
        UUID actor,
        UUID dataset,
        String key,
        JsonNode definition
    ) {
        key(key);
        requireDefinition(definition);
        UUID workspace = uuid(definition.path("workspaceId"));
        var policy = NativeAccessPolicy.parse(definition.path("policy"));
        var normalized = (ObjectNode) definition.deepCopy();
        normalized.set("policy", policy.json());
        String canonical = VclCanonical.encode(normalized);
        var existing = NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            NativeRowTransactions.head(
                connection,
                account,
                dataset,
                NativeRowTransactions.CURRENT_SCHEMA_REVISION
            );
            return reviewedBefore(connection, account, actor, dataset, key, canonical);
        });
        if (existing != null) {
            return existing;
        }
        String membership = subjects(actor, normalized);
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            // The account fence serializes same-key retries as well as grant quota and consent changes.
            var saved = reservedMeanwhile(connection, account, actor, dataset, key, canonical);
            if (saved != null) {
                return saved;
            }
            var current = NativeRowTransactions.head(
                connection,
                account,
                dataset,
                NativeRowTransactions.CURRENT_SCHEMA_REVISION
            );
            policy.validate(current);
            records(connection, current, policy);
            long association = association(connection, workspace, account, actor);
            requireReviewCapacity(connection, account);
            UUID review = UUID.randomUUID();
            JdbcNativeDatasetCatalog.execute(
                connection,
                """
                INSERT INTO cfg_native_access_review(id,account_id,actor_id,dataset_id,workspace_id,grant_id,receipt_id,reservation_key,
                    scope_digest,canonical_definition,definition_digest,review_digest,status,expected_schema_revision,
                    expected_generation,expected_data_version,association_version,membership_digest,expires_at)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,
                review,
                account,
                actor,
                dataset,
                workspace,
                UUID.randomUUID(),
                UUID.randomUUID(),
                key,
                scope,
                canonical,
                VclCanonical.sha256(canonical),
                "0".repeat(NativeSharingLimits.SHA256_HEX_CHARACTERS),
                NativeAccessReviewStatus.PREPARED.name(),
                current.schema().revision(),
                current.generation(),
                current.dataVersion(),
                association,
                membership,
                clock.instant().plus(NativeSharingLimits.REVIEW_LIFETIME).atOffset(ZoneOffset.UTC)
            );
            var reserved = load(connection, account, actor, dataset, review);
            JdbcNativeDatasetCatalog.execute(
                connection,
                "UPDATE cfg_native_access_review SET review_digest=? WHERE id=?",
                digest(reserved),
                review
            );
            return view(load(connection, account, actor, dataset, review));
        });
    }

    private static void requireDefinition(JsonNode definition) {
        closed(definition, Set.of("workspaceId", "subject", "policy"));
        uuid(definition.path("workspaceId"));
        closed(definition.path("subject"), Set.of("kind", "id"));
        require(validSubject(definition.at("/subject/kind")), "NATIVE_SCOPE_INVALID");
        uuid(definition.at("/subject/id"));
    }

    private static JsonNode reviewedBefore(
        Connection connection,
        UUID account,
        UUID actor,
        UUID dataset,
        String key,
        String canonical
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT id,actor_id,dataset_id,definition_digest FROM cfg_native_access_review WHERE account_id=? AND reservation_key=?"
            )
        ) {
            query.setObject(1, account);
            query.setString(2, key);
            try (var row = query.executeQuery()) {
                if (!row.next()) {
                    return null;
                }
                require(
                    actor.equals(row.getObject(2, UUID.class)) &&
                        dataset.equals(row.getObject(3, UUID.class)) &&
                        VclCanonical.sha256(canonical).equals(row.getString(4)),
                    "IDEMPOTENCY_KEY_REUSED"
                );
                return view(
                    load(connection, account, actor, dataset, row.getObject(1, UUID.class))
                );
            }
        }
    }

    /** Another request can take the key while the membership is read outside of the transaction. */
    private static JsonNode reservedMeanwhile(
        Connection connection,
        UUID account,
        UUID actor,
        UUID dataset,
        String key,
        String canonical
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT id,definition_digest FROM cfg_native_access_review WHERE account_id=? AND reservation_key=?"
            )
        ) {
            query.setObject(1, account);
            query.setString(2, key);
            try (var row = query.executeQuery()) {
                if (row.next()) {
                    var saved = load(
                        connection,
                        account,
                        actor,
                        dataset,
                        row.getObject(1, UUID.class)
                    );
                    require(
                        VclCanonical.sha256(canonical).equals(row.getString(2)),
                        "IDEMPOTENCY_KEY_REUSED"
                    );
                    return view(saved);
                }
            }
        }
        return null;
    }

    private void requireReviewCapacity(Connection connection, UUID account) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT COUNT(*) FROM cfg_native_access_review WHERE account_id=? AND status=? AND expires_at>?"
            )
        ) {
            query.setObject(1, account);
            query.setString(2, NativeAccessReviewStatus.PREPARED.name());
            query.setObject(3, clock.instant().atOffset(ZoneOffset.UTC));
            try (var row = query.executeQuery()) {
                row.next();
                require(row.getLong(1) < NativeSharingLimits.MAX_PREPARED_REVIEWS, "REVIEW_QUOTA");
            }
        }
    }

    @Override
    public JsonNode inspect(UUID account, UUID actor, UUID dataset, UUID review) {
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) ->
            view(load(connection, account, actor, dataset, review))
        );
    }

    @Override
    public JsonNode apply(
        UUID account,
        UUID actor,
        UUID dataset,
        UUID review,
        long revision,
        String digest,
        String key
    ) {
        var initial = NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            var saved = load(connection, account, actor, dataset, review);
            confirmation(saved, revision, digest, key);
            return saved;
        });
        if (initial.status() == NativeAccessReviewStatus.SUCCEEDED) {
            return view(initial);
        }
        var definition = NativeImportPlans.payload(initial.canonicalDefinition(), false);
        String membership = subjects(actor, definition);
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            var saved = load(connection, account, actor, dataset, review);
            confirmation(saved, revision, digest, key);
            if (saved.status() == NativeAccessReviewStatus.SUCCEEDED) {
                return view(saved);
            }
            requireApplicable(saved, scope, membership);
            var current = reviewedHead(connection, saved);
            UUID workspace = saved.workspaceId();
            require(
                association(connection, workspace, account, actor) == saved.associationVersion(),
                "ACCESS_SCOPE_CHANGED"
            );
            var policy = NativeAccessPolicy.parse(definition.path("policy"));
            policy.validate(current);
            records(connection, current, policy);
            requireGrantCapacity(connection, account);
            require(clock.instant().isBefore(saved.expiresAt()), "REVIEW_EXPIRED");
            insertGrant(connection, saved, current, definition, policy);
            String receipt = VclCanonical.encode(receipt(saved));
            JdbcNativeDatasetCatalog.execute(
                connection,
                "UPDATE cfg_native_access_review SET status=?,result_json=? WHERE id=?",
                NativeAccessReviewStatus.SUCCEEDED.name(),
                receipt,
                review
            );
            changed(connection, saved, actor, NativeAccessEvent.NATIVE_ACCESS_GRANTED, receipt);
            return view(load(connection, account, actor, dataset, review));
        });
    }

    private void requireApplicable(NativeAccessReviewRow saved, String scope, String membership) {
        require(saved.status() == NativeAccessReviewStatus.PREPARED, "REVIEW_STATE_CONFLICT");
        require(clock.instant().isBefore(saved.expiresAt()), "REVIEW_EXPIRED");
        require(
            scope.equals(saved.scopeDigest()) && membership.equals(saved.membershipDigest()),
            "ACCESS_SCOPE_CHANGED"
        );
    }

    private static NativeDataset reviewedHead(
        Connection connection,
        NativeAccessReviewRow saved
    ) throws SQLException {
        var current = NativeRowTransactions.head(
            connection,
            saved.accountId(),
            saved.datasetId(),
            saved.expectedSchemaRevision()
        );
        require(
            current.generation().equals(saved.expectedGeneration()) &&
                current.dataVersion() == saved.expectedDataVersion(),
            "VALIDATION_STALE"
        );
        return current;
    }

    private static void requireGrantCapacity(
        Connection connection,
        UUID account
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT COUNT(*) FROM cfg_native_access_grant WHERE account_id=? AND status=?"
            )
        ) {
            query.setObject(1, account);
            query.setString(2, NativeAccessGrantStatus.ACTIVE.name());
            try (var row = query.executeQuery()) {
                row.next();
                require(
                    row.getLong(1) < NativeSharingLimits.MAX_ACTIVE_GRANTS,
                    "NATIVE_GRANT_QUOTA"
                );
            }
        }
    }

    private static void insertGrant(
        Connection connection,
        NativeAccessReviewRow saved,
        NativeDataset current,
        JsonNode definition,
        NativeAccessPolicy policy
    ) throws SQLException {
        String canonical = VclCanonical.encode(policy.json());
        JdbcNativeDatasetCatalog.execute(
            connection,
            """
            INSERT INTO cfg_native_access_grant(id,account_id,workspace_id,dataset_id,schema_revision,subject_kind,subject_id,
                canonical_policy,policy_digest,revision,status,review_id,created_by)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,
            saved.grantId(),
            saved.accountId(),
            saved.workspaceId(),
            saved.datasetId(),
            current.schema().revision(),
            ResourceSubjectKind.fromWire(definition.at("/subject/kind").asText()).name(),
            uuid(definition.at("/subject/id")),
            canonical,
            VclCanonical.sha256(canonical),
            NativeSharingLimits.INITIAL_GRANT_REVISION,
            NativeAccessGrantStatus.ACTIVE.name(),
            saved.id(),
            saved.actorId()
        );
    }

    @Override
    public JsonNode list(UUID account, UUID actor, UUID dataset) {
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            NativeRowTransactions.head(
                connection,
                account,
                dataset,
                NativeRowTransactions.CURRENT_SCHEMA_REVISION
            );
            var result = JSON.arrayNode();
            try (
                var query = connection.prepareStatement(
                    "SELECT id,workspace_id,schema_revision,subject_kind,subject_id,canonical_policy,policy_digest,revision FROM cfg_native_access_grant WHERE account_id=? AND dataset_id=? AND status=? ORDER BY id LIMIT ?"
                )
            ) {
                query.setObject(1, account);
                query.setObject(2, dataset);
                query.setString(3, NativeAccessGrantStatus.ACTIVE.name());
                query.setInt(4, NativeSharingLimits.GRANT_OVERFLOW_ROWS);
                try (var row = query.executeQuery()) {
                    while (row.next()) {
                        require(
                            result.size() < NativeSharingLimits.MAX_ACTIVE_GRANTS,
                            "NATIVE_GRANT_QUOTA"
                        );
                        String policy = row.getString(6);
                        require(
                            VclCanonical.sha256(policy).equals(row.getString(7)),
                            "NATIVE_GRANT_INTEGRITY"
                        );
                        var item = result
                            .addObject()
                            .put("grantId", row.getObject(1, UUID.class).toString())
                            .put("workspaceId", row.getObject(2, UUID.class).toString())
                            .put("schemaRevision", row.getLong(3))
                            .put(
                                "subjectKind",
                                ResourceSubjectKind.fromWire(row.getString(4)).name()
                            )
                            .put("subjectId", row.getObject(5, UUID.class).toString())
                            .put("revision", row.getLong(8));
                        item.set(
                            "policy",
                            NativeAccessPolicy.parse(
                                NativeImportPlans.payload(policy, false)
                            ).json()
                        );
                    }
                }
            }
            return result;
        });
    }

    @Override
    public JsonNode revoke(
        UUID account,
        UUID actor,
        UUID dataset,
        UUID grant,
        long expectedRevision,
        String key
    ) {
        key(key);
        require(expectedRevision == NativeSharingLimits.INITIAL_GRANT_REVISION, "REVIEW_CONFLICT");
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            UUID workspace;
            try (
                var query = connection.prepareStatement(
                    "SELECT workspace_id,status,revision,revoked_key,revoked_result FROM cfg_native_access_grant WHERE id=? AND account_id=? AND dataset_id=? FOR UPDATE"
                )
            ) {
                query.setObject(1, grant);
                query.setObject(2, account);
                query.setObject(3, dataset);
                try (var row = query.executeQuery()) {
                    require(row.next(), "NATIVE_GRANT_UNAVAILABLE");
                    if (
                        NativeAccessGrantStatus.fromWire(row.getString(2)) ==
                        NativeAccessGrantStatus.REVOKED
                    ) {
                        require(
                            key.equals(row.getString(4)) &&
                                row.getLong(3) == NativeSharingLimits.REVOKED_GRANT_REVISION,
                            "IDEMPOTENCY_KEY_REUSED"
                        );
                        return NativeImportPlans.payload(row.getString(5), false);
                    }
                    require(row.getLong(3) == expectedRevision, "REVIEW_CONFLICT");
                    workspace = row.getObject(1, UUID.class);
                }
            }
            UUID receiptId = UUID.nameUUIDFromBytes(
                ("NATIVE_ACCESS_REVOKED/1:" + grant).getBytes(StandardCharsets.UTF_8)
            );
            var result = JSON.objectNode()
                .put("grantId", grant.toString())
                .put("revision", NativeSharingLimits.REVOKED_GRANT_REVISION)
                .put("status", NativeAccessGrantStatus.REVOKED.name())
                .put("receiptId", receiptId.toString());
            String canonical = VclCanonical.encode(result);
            JdbcNativeDatasetCatalog.execute(
                connection,
                "UPDATE cfg_native_access_grant SET status=?,revision=?,revoked_key=?,revoked_result=? WHERE id=?",
                NativeAccessGrantStatus.REVOKED.name(),
                NativeSharingLimits.REVOKED_GRANT_REVISION,
                key,
                canonical,
                grant
            );
            JdbcNativeDatasetCatalog.execute(
                connection,
                "UPDATE workspace_resource_accounts SET version=version+? WHERE workspace_id=? AND account_id=?",
                NativeSharingLimits.ASSOCIATION_REVISION_STEP,
                workspace,
                account
            );
            JdbcNativeDatasetCatalog.execute(
                connection,
                "INSERT INTO cfg_outbox(id,account_id,aggregate_id,event_type,payload_json) VALUES(?,?,?,?,?)",
                receiptId,
                account,
                dataset,
                NativeAccessEvent.NATIVE_ACCESS_REVOKED.name(),
                canonical
            );
            return result;
        });
    }

    private String subjects(UUID actor, JsonNode definition) {
        UUID workspace = uuid(definition.path("workspaceId"));
        String owner = identity.membership(workspace, actor).digest();
        UUID subject = uuid(definition.at("/subject/id"));
        var subjectKind = ResourceSubjectKind.fromWire(definition.at("/subject/kind").asText());
        String target = switch (subjectKind) {
            case USER -> identity.membership(workspace, subject).digest();
            case TEAM -> {
                require(identity.teamExists(workspace, subject), "NATIVE_SCOPE_INVALID");
                yield ResourceSubjectKind.TEAM.name() + ":" + subject;
            }
        };
        require(
            owner.equals(identity.membership(workspace, actor).digest()),
            "ACCESS_SCOPE_CHANGED"
        );
        return VclCanonical.sha256(owner + ":" + target);
    }

    private static long association(
        Connection connection,
        UUID workspace,
        UUID account,
        UUID actor
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT version,consented_by FROM workspace_resource_accounts WHERE workspace_id=? AND account_id=? AND active=TRUE FOR UPDATE"
            )
        ) {
            query.setObject(1, workspace);
            query.setObject(2, account);
            try (var row = query.executeQuery()) {
                require(
                    row.next() && actor.equals(row.getObject(2, UUID.class)),
                    "DATA_ACCESS_DENIED"
                );
                return row.getLong(1);
            }
        }
    }

    private static void records(
        Connection connection,
        NativeDataset dataset,
        NativeAccessPolicy policy
    ) throws SQLException {
        if (policy.allRows() || policy.recordIds().isEmpty()) {
            return;
        }
        try (
            var query = connection.prepareStatement(
                "SELECT COUNT(*) FROM " +
                    NativeSqlLayout.identifier(new NativeSqlLayout(dataset).table()) +
                    " WHERE record_id IN (" +
                    String.join(",", Collections.nCopies(policy.recordIds().size(), "?")) +
                    ")"
            )
        ) {
            int parameter = 1;
            for (UUID id : policy.recordIds()) {
                query.setObject(parameter++, id);
            }
            try (var row = query.executeQuery()) {
                row.next();
                require(row.getLong(1) == policy.recordIds().size(), "ROW_UNAVAILABLE");
            }
        }
    }

    static NativeAccessReviewRow load(
        Connection connection,
        UUID account,
        UUID actor,
        UUID dataset,
        UUID review
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT * FROM cfg_native_access_review WHERE id=? AND account_id=? AND actor_id=? AND dataset_id=? FOR UPDATE"
            )
        ) {
            query.setObject(1, review);
            query.setObject(2, account);
            query.setObject(3, actor);
            query.setObject(4, dataset);
            try (var row = query.executeQuery()) {
                require(row.next(), "REVIEW_UNAVAILABLE");
                return NativeAccessReviewRow.read(row);
            }
        }
    }

    private static String digest(NativeAccessReviewRow saved) {
        var envelope = JSON.objectNode().put("profile", "native-access-review-1");
        envelope.put("id", saved.id().toString());
        envelope.put("account_id", saved.accountId().toString());
        envelope.put("actor_id", saved.actorId().toString());
        envelope.put("dataset_id", saved.datasetId().toString());
        envelope.put("workspace_id", saved.workspaceId().toString());
        envelope.put("grant_id", saved.grantId().toString());
        envelope.put("receipt_id", saved.receiptId().toString());
        envelope.put("reservation_key", saved.reservationKey());
        envelope.put("scope_digest", saved.scopeDigest());
        envelope.put("definition_digest", saved.definitionDigest());
        envelope.put("expected_schema_revision", saved.expectedSchemaRevision());
        envelope.put("expected_generation", saved.expectedGeneration().toString());
        envelope.put("expected_data_version", saved.expectedDataVersion());
        envelope.put("association_version", saved.associationVersion());
        envelope.put("membership_digest", saved.membershipDigest());
        envelope.put("expires_at", saved.expiresAt().toString());
        return VclCanonical.sha256(VclCanonical.encode(envelope));
    }

    static void verify(NativeAccessReviewRow saved) {
        require(
            VclCanonical.sha256(saved.canonicalDefinition()).equals(saved.definitionDigest()) &&
                digest(saved).equals(saved.reviewDigest()),
            "NATIVE_GRANT_INTEGRITY"
        );
    }

    private static void confirmation(
        NativeAccessReviewRow saved,
        long revision,
        String digest,
        String key
    ) {
        verify(saved);
        require(
            revision == NativeSharingLimits.REVIEW_REVISION &&
                digest != null &&
                digest.equals(saved.reviewDigest()),
            "REVIEW_CONFLICT"
        );
        require(key != null && key.equals(saved.reservationKey()), "IDEMPOTENCY_KEY_REUSED");
    }

    private static JsonNode receipt(NativeAccessReviewRow saved) {
        return JSON.objectNode()
            .put("receiptId", saved.receiptId().toString())
            .put("reviewId", saved.id().toString())
            .put("grantId", saved.grantId().toString())
            .put("datasetId", saved.datasetId().toString())
            .put("workspaceId", saved.workspaceId().toString())
            .put("revision", NativeSharingLimits.INITIAL_GRANT_REVISION)
            .put("reviewDigest", saved.reviewDigest());
    }

    private static JsonNode view(NativeAccessReviewRow saved) {
        verify(saved);
        var result = JSON.objectNode()
            .put("reviewId", saved.id().toString())
            .put("grantId", saved.grantId().toString())
            .put("reviewRevision", NativeSharingLimits.REVIEW_REVISION)
            .put("reviewDigest", saved.reviewDigest())
            .put("status", saved.status().name())
            .put("expiresAt", saved.expiresAt().toString())
            .put("schemaRevision", saved.expectedSchemaRevision());
        result.put("idempotencyKey", saved.reservationKey());
        result.set("definition", NativeImportPlans.payload(saved.canonicalDefinition(), false));
        if (saved.resultJson() != null) {
            require(
                saved.resultJson().equals(VclCanonical.encode(receipt(saved))),
                "NATIVE_GRANT_INTEGRITY"
            );
            result.set("receipt", receipt(saved));
        }
        return result;
    }

    private static void changed(
        Connection connection,
        NativeAccessReviewRow saved,
        UUID actor,
        NativeAccessEvent event,
        String payload
    ) throws SQLException {
        UUID workspace = saved.workspaceId();
        UUID account = saved.accountId();
        JdbcNativeDatasetCatalog.execute(
            connection,
            "UPDATE workspace_resource_accounts SET version=version+? WHERE workspace_id=? AND account_id=?",
            NativeSharingLimits.ASSOCIATION_REVISION_STEP,
            workspace,
            account
        );
        JdbcNativeDatasetCatalog.execute(
            connection,
            "INSERT INTO workspace_resource_audit(id,workspace_id,account_id,actor_id,action,subject_id) VALUES(?,?,?,?,?,?)",
            saved.receiptId(),
            workspace,
            account,
            actor,
            event.name(),
            saved.grantId()
        );
        JdbcNativeDatasetCatalog.execute(
            connection,
            "INSERT INTO cfg_outbox(id,account_id,aggregate_id,event_type,payload_json) VALUES(?,?,?,?,?)",
            saved.receiptId(),
            account,
            saved.datasetId(),
            event.name(),
            payload
        );
    }

    private static void key(String value) {
        require(
            value != null &&
                !value.isBlank() &&
                value.length() <= NativeSharingLimits.MAX_IDEMPOTENCY_KEY_CHARACTERS &&
                value.indexOf('\0') < 0,
            "IDEMPOTENCY_KEY_INVALID"
        );
    }

    private static boolean validSubject(JsonNode value) {
        if (!value.isTextual()) {
            return false;
        }
        try {
            ResourceSubjectKind.fromWire(value.textValue());
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static UUID uuid(JsonNode value) {
        try {
            require(value.isTextual(), "NATIVE_SCOPE_INVALID");
            UUID id = UUID.fromString(value.textValue());
            require(id.toString().equals(value.textValue()), "NATIVE_SCOPE_INVALID");
            return id;
        } catch (IllegalArgumentException invalid) {
            throw new VclException("NATIVE_SCOPE_INVALID", "");
        }
    }

    private static void closed(JsonNode value, Set<String> fields) {
        require(
            value != null &&
                value.isObject() &&
                value.size() == fields.size() &&
                fields.stream().allMatch(value::has),
            "REQUEST_FIELDS_INVALID"
        );
    }

    private static void require(boolean condition, String code) {
        if (!condition) {
            throw new VclException(code, "");
        }
    }
}

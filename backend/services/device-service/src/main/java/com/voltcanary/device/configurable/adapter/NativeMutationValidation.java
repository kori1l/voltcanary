package com.voltcanary.device.configurable.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.device.configurable.domain.NativeDataset;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclDocument;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclMetadata;
import com.voltcanary.vcl.VclMutationOperation;
import com.voltcanary.vcl.VclParser;
import com.voltcanary.vcl.VclReferenceResourceKind;
import com.voltcanary.vcl.VclReferenceTarget;
import com.voltcanary.vcl.VclRegistry;
import com.voltcanary.vcl.VclType;
import com.voltcanary.vcl.VclUnits;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

final class NativeMutationValidation {

    private static final int EXISTENCE_RESULT_ROWS = 1;

    static final VclParser PARSER = new VclParser();
    private static final VclCompiler COMPILER = new VclCompiler(
        new VclRegistry(PARSER),
        VclUnits.standard()
    );

    /** A row that a mutation points at; the created row may point at itself. */
    private record Referenced(UUID value, UUID createdId, VclMutationOperation operation) {}

    private NativeMutationValidation() {}

    static String compile(
        Connection connection,
        NativeDataset dataset,
        String scope,
        VclDocument document,
        UUID createdId
    ) throws SQLException {
        return compile(connection, dataset, scope, document, createdId, null);
    }

    static String compile(
        Connection connection,
        NativeDataset dataset,
        String scope,
        VclDocument document,
        UUID createdId,
        NativeImportReferences resolved
    ) throws SQLException {
        return compile(connection, dataset, scope, document, createdId, resolved, null);
    }

    static String compile(
        Connection connection,
        NativeDataset dataset,
        String scope,
        VclDocument document,
        UUID createdId,
        NativeImportReferences resolved,
        NativeReadScope access
    ) throws SQLException {
        if (document.kind() != VclDocument.Kind.MUTATION) {
            throw new VclException("MUTATION_REQUIRED", "");
        }
        NativeSharedMutationChecks.fields(access, dataset, document);
        var references = references(connection, dataset, document, createdId, resolved, access);
        var metadata = metadata(dataset, scope, references);
        String canonical = COMPILER.compile(document, metadata).canonicalDocument();
        NativeSharedMutationChecks.rows(connection, access, dataset, document);
        var spec = PARSER.parse(canonical).spec();
        encodable(dataset, spec);
        if (
            !spec.path("expectedRowVersion").isNull() &&
            Long.parseLong(spec.path("expectedRowVersion").asText()) <= 0
        ) {
            throw new VclException("ROW_VERSION_INVALID", "");
        }
        return canonical;
    }

    /** The types of all rows the mutation refers to, each one authorized. */
    private static Map<UUID, VclType> references(
        Connection connection,
        NativeDataset dataset,
        VclDocument document,
        UUID createdId,
        NativeImportReferences resolved,
        NativeReadScope access
    ) throws SQLException {
        var references = new LinkedHashMap<UUID, VclType>();
        for (String group : List.of("key", "values")) {
            for (var pair : document.spec().path(group)) {
                UUID fieldId = UUID.fromString(pair.path("fieldId").asText());
                if (VclType.from(pair.path("literal")).kind() == VclType.Kind.REF) {
                    UUID value = UUID.fromString(pair.at("/literal/value").asText());
                    var type = fieldId.equals(dataset.recordIdFieldId())
                        ? ownRow(connection, dataset, value)
                        : reference(
                              connection,
                              dataset,
                              fieldId,
                              new Referenced(value, createdId, document.mutationOperation()),
                              resolved,
                              access
                          );
                    var previous = references.putIfAbsent(value, type);
                    if (previous != null) {
                        previous.compatible(type, "");
                    }
                }
            }
        }
        return references;
    }

    private static VclType ownRow(
        Connection connection,
        NativeDataset dataset,
        UUID value
    ) throws SQLException {
        if (!record(connection, dataset, value)) {
            throw new VclException("ROW_UNAVAILABLE", "");
        }
        return new VclType(
            VclType.Kind.REF,
            false,
            "1",
            VclReferenceTarget.dataset(dataset.schema().id())
        );
    }

    private static VclType reference(
        Connection connection,
        NativeDataset dataset,
        UUID fieldId,
        Referenced referenced,
        NativeImportReferences resolved,
        NativeReadScope access
    ) throws SQLException {
        var field = dataset.schema().field(fieldId);
        var type = VclType.from(field);
        if (type.kind() != VclType.Kind.REF) {
            throw new VclException("TYPE_MISMATCH", "");
        }
        NativeSharedMutationChecks.reference(
            connection,
            access,
            dataset,
            type.referenceTarget(),
            referenced.value(),
            referenced.createdId(),
            referenced.operation()
        );
        if (resolved == null || !resolved.permits(type.referenceTarget(), referenced.value())) {
            authorize(
                connection,
                dataset,
                type.referenceTarget(),
                referenced.value(),
                referenced.createdId(),
                referenced.operation()
            );
        }
        return type;
    }

    private static VclMetadata metadata(
        NativeDataset dataset,
        String scope,
        Map<UUID, VclType> references
    ) {
        return new VclMetadata() {
            public String accessScopeDigest() {
                return scope;
            }

            public Optional<Snapshot> dataset(UUID id, long revision) {
                return id.equals(dataset.schema().id()) && revision == dataset.schema().revision()
                    ? Optional.of(new Snapshot(id, revision, dataset.metadata()))
                    : Optional.empty();
            }

            public Optional<Snapshot> binding(UUID id, long revision) {
                return Optional.empty();
            }

            public boolean permits(Resource kind, UUID id) {
                return kind == Resource.REFERENCE && references.containsKey(id);
            }

            public Optional<VclType> referenceType(UUID id) {
                return Optional.ofNullable(references.get(id));
            }
        };
    }

    private static void encodable(NativeDataset dataset, JsonNode spec) {
        for (String group : List.of("key", "values")) {
            for (var pair : spec.path(group)) {
                UUID id = UUID.fromString(pair.path("fieldId").asText());
                if (!id.equals(dataset.recordIdFieldId())) {
                    NativeRowCodec.encode(dataset.schema(), id, pair.path("literal"));
                }
            }
        }
    }

    private static void authorize(
        Connection connection,
        NativeDataset dataset,
        VclReferenceTarget target,
        UUID id,
        UUID createdId,
        VclMutationOperation operation
    ) throws SQLException {
        switch (target) {
            case VclReferenceTarget.Dataset reference -> authorizeDataset(
                connection,
                dataset,
                reference,
                id,
                createdId,
                operation
            );
            case VclReferenceTarget.Resource resource -> authorizeResource(
                connection,
                dataset,
                resource.resourceKind(),
                id
            );
        }
    }

    private static void authorizeDataset(
        Connection connection,
        NativeDataset dataset,
        VclReferenceTarget.Dataset reference,
        UUID id,
        UUID createdId,
        VclMutationOperation operation
    ) throws SQLException {
        UUID targetId = reference.datasetId();
        if (
            targetId.equals(dataset.schema().id()) &&
            operation == VclMutationOperation.INSERT &&
            id.equals(createdId)
        ) {
            return;
        }
        var destination = JdbcNativeDatasetCatalog.definition(
            connection,
            dataset.accountId(),
            targetId,
            NativeRowTransactions.CURRENT_SCHEMA_REVISION,
            true
        ).orElseThrow(() -> new VclException("REFERENCE_TARGET_UNAVAILABLE", ""));
        if (!record(connection, destination, id)) {
            throw new VclException("REFERENCE_TARGET_UNAVAILABLE", "");
        }
    }

    private static void authorizeResource(
        Connection connection,
        NativeDataset dataset,
        VclReferenceResourceKind resourceKind,
        UUID id
    ) throws SQLException {
        String sql = switch (resourceKind) {
            case DEVICE -> "SELECT 1 FROM devices WHERE account_id=? AND id=? AND status<>?";
            case SOURCE -> "SELECT 1 FROM data_sources s JOIN devices d ON d.id=s.device_id WHERE d.account_id=? AND s.id=? AND s.status<>? AND d.status<>?";
            case LOCATION -> "SELECT 1 FROM locations WHERE account_id=? AND id=?";
            case VARIABLE -> "SELECT 1 FROM device_variables WHERE account_id=? AND id=? AND archived=FALSE";
            case SCHEDULE -> """
            SELECT 1 FROM operating_schedule_revisions r JOIN devices d ON d.id=r.device_id AND d.account_id=r.account_id
            WHERE r.account_id=? AND r.schedule_id=? AND d.status<>? LIMIT ?
            """;
            case OPERATIONAL_FACT -> """
            SELECT 1 FROM operational_fact_revisions r JOIN devices d ON d.id=r.device_id AND d.account_id=r.account_id
            WHERE r.account_id=? AND r.event_id=? AND d.status<>? LIMIT ?
            """;
            case SPATIAL_FEATURE -> """
            SELECT 1 FROM cfg_circle_feature f JOIN cfg_circle_feature_revision r
                ON r.feature_id=f.id AND r.revision=f.head_revision
            WHERE f.account_id=? AND f.id=?
            """;
        };
        try (var query = connection.prepareStatement(sql)) {
            query.setObject(1, dataset.accountId());
            query.setObject(2, id);
            switch (resourceKind) {
                case DEVICE -> query.setString(3, DeviceStatus.DECOMMISSIONED.name());
                case SOURCE -> {
                    query.setString(3, SourceStatus.REVOKED.name());
                    query.setString(4, DeviceStatus.DECOMMISSIONED.name());
                }
                case SCHEDULE, OPERATIONAL_FACT -> {
                    query.setString(3, DeviceStatus.DECOMMISSIONED.name());
                    query.setInt(4, EXISTENCE_RESULT_ROWS);
                }
                case LOCATION, VARIABLE, SPATIAL_FEATURE -> {
                }
            }
            try (var rows = query.executeQuery()) {
                if (!rows.next()) {
                    throw new VclException("REFERENCE_TARGET_UNAVAILABLE", "");
                }
            }
        }
    }

    static boolean record(
        Connection connection,
        NativeDataset dataset,
        UUID id
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT 1 FROM " +
                    NativeSqlLayout.identifier(new NativeSqlLayout(dataset).table()) +
                    " WHERE record_id=?"
            )
        ) {
            query.setObject(1, id);
            try (var rows = query.executeQuery()) {
                return rows.next();
            }
        }
    }
}

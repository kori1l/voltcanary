package com.voltcanary.device.configurable.adapter;

import com.voltcanary.device.configurable.domain.NativeDataset;
import com.voltcanary.device.configurable.domain.NativeDatasetStatus;
import com.voltcanary.device.configurable.domain.PlainJson;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclReferenceTarget;
import com.voltcanary.vcl.VclType;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** No edge store is introduced for ordinary inline references. Deletion checks require actual bounded indexes. */
final class NativeReferenceGuards {

    private record Reference(UUID dataset, long revision, UUID field) {}

    private static final int MAX_CHECKED_RECORDS = 500;
    private static final int MAX_INCOMING_REFERENCES = 32;

    private NativeReferenceGuards() {}

    static void deleting(
        Connection connection,
        NativeDataset target,
        UUID record
    ) throws SQLException {
        deleting(connection, target, record, false);
    }

    static void deleting(
        Connection connection,
        NativeDataset target,
        UUID record,
        boolean replacement
    ) throws SQLException {
        deleting(connection, target, Set.of(record), replacement);
    }

    static void replacing(
        Connection connection,
        NativeDataset target,
        Set<UUID> records
    ) throws SQLException {
        if (!records.isEmpty()) {
            deleting(connection, target, records, true);
        }
    }

    private static void deleting(
        Connection connection,
        NativeDataset target,
        Set<UUID> records,
        boolean replacement
    ) throws SQLException {
        if (records.size() > MAX_CHECKED_RECORDS || (!replacement && records.size() != 1)) {
            throw new VclException("REFERENCE_CHECK_LIMIT", "");
        }
        var incoming = incoming(connection, target);
        if (incoming.size() > MAX_INCOMING_REFERENCES) {
            throw new VclException("REFERENCE_CHECK_LIMIT", "");
        }
        for (var reference : incoming) {
            if (replacement && reference.dataset().equals(target.schema().id())) {
                continue;
            }
            requireUnreferenced(connection, target, reference, records);
        }
    }

    private static List<Reference> incoming(
        Connection connection,
        NativeDataset target
    ) throws SQLException {
        var incoming = new ArrayList<Reference>();
        try (
            var query = connection.prepareStatement(
                """
                SELECT d.id,d.schema_revision,f.field_id,f.definition_json FROM cfg_dataset d JOIN cfg_field f
                ON f.dataset_id=d.id AND f.schema_revision=d.schema_revision WHERE d.account_id=? AND d.status=?
                """
            )
        ) {
            query.setObject(1, target.accountId());
            query.setString(2, NativeDatasetStatus.READY.name());
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    try {
                        var field = PlainJson.MAPPER.readTree(rows.getString("definition_json"));
                        if (
                            VclType.from(field).referenceTarget() instanceof
                                VclReferenceTarget.Dataset reference &&
                            reference.datasetId().equals(target.schema().id())
                        ) {
                            incoming.add(
                                new Reference(
                                    rows.getObject("id", UUID.class),
                                    rows.getLong("schema_revision"),
                                    rows.getObject("field_id", UUID.class)
                                )
                            );
                        }
                    } catch (IOException invalid) {
                        throw new VclException("SCHEMA_INTEGRITY", "");
                    }
                }
            }
        }
        return incoming;
    }

    private static void requireUnreferenced(
        Connection connection,
        NativeDataset target,
        Reference reference,
        Set<UUID> records
    ) throws SQLException {
        var source = JdbcNativeDatasetCatalog.definition(
            connection,
            target.accountId(),
            reference.dataset(),
            reference.revision(),
            true
        ).orElseThrow();
        if (!source.schema().indexes().contains(reference.field())) {
            throw new VclException("INDEX_REQUIRED", "");
        }
        NativeCatalogReadiness.verify(connection, new NativeSqlLayout(source));
        String sql =
            "SELECT 1 FROM " +
            NativeSqlLayout.identifier(new NativeSqlLayout(source).table()) +
            " WHERE " +
            NativeSqlLayout.identifier(NativeSqlLayout.column(reference.field())) +
            " IN (" +
            String.join(",", Collections.nCopies(records.size(), "?")) +
            ")" +
            (reference.dataset().equals(target.schema().id()) ? " AND record_id<>?" : "") +
            " LIMIT 1";
        try (var query = connection.prepareStatement(sql)) {
            int parameter = 1;
            for (UUID record : records) {
                query.setObject(parameter++, record);
            }
            if (reference.dataset().equals(target.schema().id())) {
                query.setObject(parameter, records.iterator().next());
            }
            try (var rows = query.executeQuery()) {
                if (rows.next()) {
                    throw new VclException("ROW_REFERENCED", "");
                }
            }
        }
    }
}

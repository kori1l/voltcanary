package com.voltcanary.alert.configurable.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.alert.configurable.domain.AutomationGrantScope;
import com.voltcanary.alert.configurable.domain.AutomationGrantStatus;
import com.voltcanary.alert.configurable.domain.GrantReviewStatus;
import com.voltcanary.alert.configurable.port.DatasetDependencies;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import java.sql.SQLException;
import java.time.ZoneOffset;
import java.util.UUID;
import javax.sql.DataSource;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class NativeDatasetDependencies implements DatasetDependencies {

    private static final int MAX_DEPENDENCIES = 500;
    private static final int SCAN_LOOKAHEAD_ROWS = MAX_DEPENDENCIES + 1;
    private static final int MAX_DEFINITION_BYTES = 1_048_576;
    private static final long MAX_SCANNED_DEFINITION_BYTES = 8L * MAX_DEFINITION_BYTES;
    private static final int QUERY_TIMEOUT_SECONDS = 2;
    private static final long MIN_SCHEMA_REVISION = 1;
    private final DataSource source;

    @Override
    public JsonNode inspect(UUID account, UUID dataset, long revision) {
        if (revision < MIN_SCHEMA_REVISION) throw new VclException("SCHEMA_REVISION_CONFLICT", "");
        var output = JsonNodeFactory.instance
            .objectNode()
            .put("owner", "alerts")
            .put("accountId", account.toString())
            .put("datasetId", dataset.toString())
            .put("schemaRevision", revision)
            .put("complete", true);
        var dependencies = output.putArray("dependencies");
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            connection.setReadOnly(true);
            connection.setTransactionIsolation(java.sql.Connection.TRANSACTION_REPEATABLE_READ);
            var now = GrantSql.now(connection).atOffset(ZoneOffset.UTC);
            try (
                var query = connection.prepareStatement(
                    """
                    SELECT id,rule_id,epoch,definition_digest,
                        CASE WHEN OCTET_LENGTH(canonical_definition)<=? THEN canonical_definition ELSE NULL END
                    FROM cfg_automation_grant WHERE account_id=? AND status=? AND expires_at>?
                    ORDER BY id LIMIT ?
                    """
                )
            ) {
                query.setInt(1, MAX_DEFINITION_BYTES);
                query.setObject(2, account);
                query.setString(3, AutomationGrantStatus.ACTIVE.name());
                query.setObject(4, now);
                query.setInt(5, SCAN_LOOKAHEAD_ROWS);
                query.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
                int scanned = 0;
                long bytes = 0;
                try (var rows = query.executeQuery()) {
                    while (rows.next()) {
                        if (++scanned > MAX_DEPENDENCIES) throw new VclException(
                            "DEPENDENCY_SCAN_LIMIT",
                            ""
                        );
                        String definition = rows.getString(5);
                        if (
                            definition == null ||
                            !VclCanonical.sha256(definition).equals(rows.getString(4))
                        ) {
                            throw new VclException("GRANT_STATE_CORRUPT", "");
                        }
                        bytes += definition
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8)
                            .length;
                        if (bytes > MAX_SCANNED_DEFINITION_BYTES) throw new VclException(
                            "DEPENDENCY_SCAN_LIMIT",
                            ""
                        );
                        var scope = AutomationGrantScope.parse(GrantJson.read(definition));
                        if (
                            scope
                                .datasets()
                                .stream()
                                .noneMatch(
                                    target ->
                                        target.id().equals(dataset) &&
                                        target.schemaRevision() == revision
                                )
                        ) continue;
                        dependencies
                            .addObject()
                            .put("id", rows.getObject(1, UUID.class).toString())
                            .put("kind", "AUTOMATION_GRANT")
                            .put("ruleId", rows.getObject(2, UUID.class).toString())
                            .put("epoch", Long.toString(rows.getLong(3)))
                            .put("definitionDigest", rows.getString(4))
                            .put("blocking", true);
                    }
                }
            }
            try (
                var query = connection.prepareStatement(
                    """
                    SELECT id,rule_id,revision,status,review_digest,
                        CASE WHEN OCTET_LENGTH(canonical_definition)<=? THEN canonical_definition ELSE NULL END
                    FROM cfg_grant_review WHERE account_id=? AND status IN (?,?,?)
                        AND expires_at>? ORDER BY id LIMIT ?
                    """
                )
            ) {
                query.setInt(1, MAX_DEFINITION_BYTES);
                query.setObject(2, account);
                query.setString(3, GrantReviewStatus.PREPARED.name());
                query.setString(4, GrantReviewStatus.APPLYING.name());
                query.setString(5, GrantReviewStatus.UNKNOWN.name());
                query.setObject(6, now);
                query.setInt(7, SCAN_LOOKAHEAD_ROWS);
                query.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
                int scanned = 0;
                long bytes = 0;
                try (var rows = query.executeQuery()) {
                    while (rows.next()) {
                        if (++scanned > MAX_DEPENDENCIES) throw new VclException(
                            "DEPENDENCY_SCAN_LIMIT",
                            ""
                        );
                        String definition = rows.getString(6);
                        if (definition == null) throw new VclException("GRANT_STATE_CORRUPT", "");
                        bytes += definition
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8)
                            .length;
                        if (bytes > MAX_SCANNED_DEFINITION_BYTES) throw new VclException(
                            "DEPENDENCY_SCAN_LIMIT",
                            ""
                        );
                        var scope = AutomationGrantScope.parse(GrantJson.read(definition));
                        if (
                            scope
                                .datasets()
                                .stream()
                                .noneMatch(
                                    target ->
                                        target.id().equals(dataset) &&
                                        target.schemaRevision() == revision
                                )
                        ) continue;
                        if (dependencies.size() >= MAX_DEPENDENCIES) throw new VclException(
                            "DEPENDENCY_SCAN_LIMIT",
                            ""
                        );
                        dependencies
                            .addObject()
                            .put("id", rows.getObject(1, UUID.class).toString())
                            .put("kind", "GRANT_REVIEW")
                            .put("ruleId", rows.getObject(2, UUID.class).toString())
                            .put("revision", Long.toString(rows.getLong(3)))
                            .put("state", GrantReviewStatus.valueOf(rows.getString(4)).name())
                            .put("reviewDigest", rows.getString(5))
                            .put(
                                "blocking",
                                GrantReviewStatus.valueOf(rows.getString(4)) !=
                                    GrantReviewStatus.PREPARED
                            );
                    }
                }
            }
            connection.commit();
        } catch (SQLException unavailable) {
            throw new VclException("DEPENDENCY_OWNER_UNAVAILABLE", "");
        }
        output.put("cutDigest", VclCanonical.sha256(VclCanonical.encode(dependencies)));
        return output;
    }
}

package com.voltcanary.device.configurable.adapter;

import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.device.configurable.domain.SourceMappingReceipt;
import com.voltcanary.device.configurable.port.SourceMappingReceipts;
import com.voltcanary.device.event.SourceRuntimeConfigEventPublisher;
import com.voltcanary.device.repository.DataSourceRepository;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclSourceBindingDescription;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class JdbcSourceMappingReceipts implements SourceMappingReceipts {

    private final JdbcTemplate jdbc;
    private final DataSourceRepository sources;
    private final SourceRuntimeConfigEventPublisher publisher;

    public Optional<Revision> latest(VclSourceBindingDescription source, UUID field) {
        return jdbc
            .query(
                """
                SELECT base_revision,applied_revision,snapshot_id,definition_digest,review_digest,canonical_conversion,review_scope_digest
                FROM cfg_source_mapping_receipt WHERE source_id=? AND account_id=? AND device_id=? AND field_id=?
                    AND applied_revision<=?
                ORDER BY applied_revision DESC LIMIT 1
                """,
                (row, index) ->
                    new Revision(
                        row.getLong(1),
                        row.getLong(2),
                        row.getObject(3, UUID.class),
                        row.getString(4),
                        row.getString(5),
                        row.getString(6),
                        row.getString(7)
                    ),
                source.id(),
                source.accountId(),
                source.deviceId(),
                field,
                source.schemaRevision()
            )
            .stream()
            .findFirst();
    }

    public Optional<SourceMappingReceipt> find(VclSourceBindingDescription base, String digest) {
        return jdbc
            .query(
                """
                SELECT device_id,field_id,applied_revision,snapshot_id,definition_digest FROM cfg_source_mapping_receipt
                WHERE source_id=? AND account_id=? AND review_digest=? AND base_revision=? AND review_scope_digest=?
                """,
                (row, index) ->
                    new SourceMappingReceipt(
                        base.id(),
                        row.getObject(1, UUID.class),
                        row.getObject(2, UUID.class),
                        digest,
                        row.getLong(3),
                        row.getObject(4, UUID.class),
                        row.getString(5)
                    ),
                base.id(),
                base.accountId(),
                digest,
                base.schemaRevision(),
                base.accessScopeDigest()
            )
            .stream()
            .findFirst();
    }

    public void lockAccount(UUID actor) {
        if (
            jdbc
                .queryForList(
                    "SELECT id FROM accounts WHERE user_id=? AND status=? FOR UPDATE",
                    UUID.class,
                    actor,
                    AccountStatus.ACTIVE.name()
                )
                .isEmpty()
        ) {
            throw new VclException("ACCOUNT_ACCESS_REVOKED", "");
        }
    }

    public void lockSource(UUID id, UUID account) {
        if (
            jdbc
                .queryForList(
                    """
                    SELECT s.id FROM data_sources s JOIN devices d ON s.device_id=d.id
                    WHERE s.id=? AND d.account_id=? FOR UPDATE
                    """,
                    UUID.class,
                    id,
                    account
                )
                .isEmpty()
        ) {
            throw new VclException("SOURCE_BINDING_UNAVAILABLE", "");
        }
    }

    public Source source(UUID id) {
        var entity = sources
            .findById(id)
            .orElseThrow(() -> new VclException("SOURCE_BINDING_UNAVAILABLE", ""));
        return new Source(entity.getMappingJson(), entity.getUpdatedAt());
    }

    public void updateAndPublish(UUID account, UUID id, String mapping, Instant updatedAt) {
        var entity = sources
            .findById(id)
            .orElseThrow(() -> new VclException("SOURCE_BINDING_UNAVAILABLE", ""));
        entity.setMappingJson(mapping);
        entity.setUpdatedAt(updatedAt);
        publisher.publish(account, entity);
    }

    public void append(
        VclSourceBindingDescription base,
        SourceMappingReceipt result,
        String conversion
    ) {
        jdbc.update(
            """
            INSERT INTO cfg_source_mapping_receipt(source_id,review_digest,account_id,device_id,field_id,
                base_revision,applied_revision,snapshot_id,definition_digest,canonical_conversion,review_scope_digest)
            VALUES(?,?,?,?,?,?,?,?,?,?,?)
            """,
            base.id(),
            result.mappingDigest(),
            base.accountId(),
            result.deviceId(),
            result.fieldId(),
            base.schemaRevision(),
            result.schemaRevision(),
            result.schemaSnapshotId(),
            result.definitionDigest(),
            conversion,
            base.accessScopeDigest()
        );
    }
}

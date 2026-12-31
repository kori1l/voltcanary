package com.voltcanary.device.configurable.adapter;

import com.voltcanary.device.configurable.domain.NativeDatasetStatus;
import com.voltcanary.device.configurable.domain.NativeGenerationStatus;
import com.voltcanary.device.configurable.port.NativeAccountArchive;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Joins account deletion's transaction and row fence; retained evidence cannot become active again. */
@Service
@RequiredArgsConstructor
public class JdbcNativeAccountArchive implements NativeAccountArchive {

    private final JdbcTemplate jdbc;
    private final EntityManager entities;

    public void archive(UUID accountId) {
        // Flush the managed DELETED status first: native jobs lock/check this same account row.
        entities.flush();
        jdbc.update(
            "UPDATE cfg_native_history_lease SET released_at=CURRENT_TIMESTAMP WHERE account_id=? AND released_at IS NULL AND expires_at>CURRENT_TIMESTAMP",
            accountId
        );
        jdbc.update(
            "UPDATE cfg_native_access_grant SET status='REVOKED',revision=revision+1 WHERE account_id=? AND status='ACTIVE'",
            accountId
        );
        jdbc.update(
            "UPDATE cfg_native_access_review SET status='CANCELLED' WHERE account_id=? AND status='PREPARED'",
            accountId
        );
        jdbc.update(
            "UPDATE cfg_native_schema_migration SET status='CANCELLED',outcome_code='ACCOUNT_ARCHIVED' WHERE account_id=? AND status IN ('RESERVED','PREPARED','APPLYING','UNKNOWN')",
            accountId
        );
        jdbc.update("DELETE FROM cfg_import_artifact WHERE account_id=?", accountId);
        jdbc.update(
            "UPDATE cfg_import_job SET status='CANCELLED' WHERE account_id=? AND status='PREPARED'",
            accountId
        );
        jdbc.update(
            "UPDATE cfg_import_progress SET status='CANCELLED',revision=revision+1,outcome_code='ACCOUNT_ARCHIVED',updated_at=CURRENT_TIMESTAMP WHERE account_id=? AND status IN ('RUNNING','PARTIAL','FAILED')",
            accountId
        );
        jdbc.update(
            "UPDATE cfg_native_generation SET status=? WHERE account_id=?",
            NativeGenerationStatus.ARCHIVED.name(),
            accountId
        );
        jdbc.update("DELETE FROM cfg_native_query_snapshot WHERE account_id=?", accountId);
        jdbc.update(
            "UPDATE cfg_dataset SET status=?,updated_at=CURRENT_TIMESTAMP WHERE account_id=? AND status<>?",
            NativeDatasetStatus.ARCHIVED.name(),
            accountId,
            NativeDatasetStatus.ARCHIVED.name()
        );
        jdbc.update(
            """
            UPDATE cfg_collection_review SET status='CANCELLED',updated_at=CURRENT_TIMESTAMP
            WHERE account_id=? AND status IN ('RESERVED','PREPARED','APPLYING','UNKNOWN')
            """,
            accountId
        );
        jdbc.update(
            "UPDATE cfg_row_review SET status='CANCELLED',updated_at=CURRENT_TIMESTAMP WHERE account_id=? AND status IN ('RESERVED','PREPARED','APPLYING','UNKNOWN')",
            accountId
        );
    }
}

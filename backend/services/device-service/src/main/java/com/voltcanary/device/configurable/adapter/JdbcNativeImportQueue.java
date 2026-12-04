package com.voltcanary.device.configurable.adapter;

import com.voltcanary.device.configurable.domain.NativeImportLimits;
import com.voltcanary.device.configurable.domain.NativeImportProgressState;
import com.voltcanary.device.configurable.port.NativeImportQueue;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class JdbcNativeImportQueue implements NativeImportQueue {

    private final JdbcTemplate jdbc;

    public List<Pending> pending(Instant now) {
        return jdbc.query(
            """
            SELECT job_id,account_id,actor_id,revision FROM (
                SELECT job_id,account_id,actor_id,revision,updated_at,
                    ROW_NUMBER() OVER (PARTITION BY account_id ORDER BY updated_at,job_id) AS account_rank
                FROM cfg_import_progress WHERE status=?
                  AND (worker_retry_after IS NULL OR worker_retry_after<=?)
            ) pending WHERE account_rank=? ORDER BY updated_at,job_id LIMIT ?
            """,
            (row, number) ->
                new Pending(
                    row.getObject("job_id", UUID.class),
                    row.getObject("account_id", UUID.class),
                    row.getObject("actor_id", UUID.class),
                    row.getLong("revision")
                ),
            NativeImportProgressState.RUNNING.name(),
            now.atOffset(ZoneOffset.UTC),
            NativeImportLimits.FIRST_ACCOUNT_JOB_RANK,
            NativeImportLimits.PENDING_IMPORT_BATCH_SIZE
        );
    }

    public void defer(Pending job, Instant retryAfter) {
        jdbc.update(
            """
            UPDATE cfg_import_progress SET worker_retry_after=?
            WHERE job_id=? AND account_id=? AND actor_id=? AND revision=? AND status=?
            """,
            retryAfter.atOffset(ZoneOffset.UTC),
            job.id(),
            job.account(),
            job.actor(),
            job.revision(),
            NativeImportProgressState.RUNNING.name()
        );
    }
}

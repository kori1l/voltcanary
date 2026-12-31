package com.voltcanary.analytics.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Claims skip rows of other workers, so the caller needs an open transaction for the row lock. */
@Repository
@RequiredArgsConstructor
public class AnalyticsJobClaimRepository {

    private final JdbcTemplate jdbc;

    /** The oldest job without an owner: a running one whose lease ended, or a pending one. */
    public Optional<UUID> lockNext(boolean includePending, Instant staleBefore) {
        return jdbc
            .query(
                """
                select id
                from analytics_jobs
                where (status = 'PENDING' and ? = true)
                   or (
                        status = 'RUNNING'
                        and locked_at is not null
                        and locked_at < ?
                   )
                order by created_at asc
                limit 1
                for update skip locked
                """,
                (rs, rowNum) -> rs.getObject("id", UUID.class),
                includePending,
                Timestamp.from(staleBefore)
            )
            .stream()
            .findFirst();
    }

    public void markRunning(UUID id, String owner, Instant now) {
        jdbc.update(
            """
            update analytics_jobs
            set status = 'RUNNING',
                started_at = coalesce(started_at, ?),
                locked_at = ?,
                locked_by = ?,
                error_message = null
            where id = ?
            """,
            Timestamp.from(now),
            Timestamp.from(now),
            owner,
            id
        );
    }
}

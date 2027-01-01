package com.voltcanary.common.web;

import java.lang.management.ManagementFactory;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

public final class JdbcSchedulerLease {

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final java.util.function.BiConsumer<String, Boolean> observer;
    private final Clock clock;
    private final String ownerId =
        ManagementFactory.getRuntimeMXBean().getName() + ":" + UUID.randomUUID();

    public JdbcSchedulerLease(
        JdbcTemplate jdbcTemplate,
        PlatformTransactionManager transactionManager,
        java.util.function.BiConsumer<String, Boolean> observer
    ) {
        this(jdbcTemplate, transactionManager, observer, Clock.systemUTC());
    }

    public JdbcSchedulerLease(
        JdbcTemplate jdbcTemplate,
        PlatformTransactionManager transactionManager,
        java.util.function.BiConsumer<String, Boolean> observer,
        Clock clock
    ) {
        this.clock = clock;
        this.jdbcTemplate = jdbcTemplate;
        this.observer = observer;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(
            TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );
    }

    public boolean acquire(String lockName, Duration lease) {
        boolean acquired = transactionTemplate.execute(status -> {
            Instant now = clock.instant();
            Instant lockedUntil = now.plus(lease);
            int updated = jdbcTemplate.update(
                """
                update scheduler_locks
                set locked_until = ?, locked_at = ?, locked_by = ?
                where lock_name = ? and locked_until <= ?
                """,
                Timestamp.from(lockedUntil),
                Timestamp.from(now),
                ownerId,
                lockName,
                Timestamp.from(now)
            );
            if (updated == 1) {
                return true;
            }
            return (
                com.voltcanary.common.web.JdbcInsertIfAbsent.insert(
                    jdbcTemplate,
                    "scheduler_locks",
                    java.util.List.of("lock_name", "locked_until", "locked_at", "locked_by"),
                    java.util.List.of("lock_name"),
                    lockName,
                    Timestamp.from(lockedUntil),
                    Timestamp.from(now),
                    ownerId
                ) == 1
            );
        });
        observer.accept(lockName, acquired);
        return acquired;
    }

    public void release(String lockName) {
        transactionTemplate.executeWithoutResult(status ->
            jdbcTemplate.update(
                """
                update scheduler_locks
                set locked_until = ?, locked_at = ?
                where lock_name = ? and locked_by = ?
                """,
                Timestamp.from(clock.instant()),
                Timestamp.from(clock.instant()),
                lockName,
                ownerId
            )
        );
    }
}

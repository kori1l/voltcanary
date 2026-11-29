package com.voltcanary.device.service;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Repair legacy/missed inactive-owner projections in bounded, idempotent batches. */
@Service
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(prefix = "app.kafka", name = "publish-enabled", havingValue = "true")
public class SourceRuntimeReconciliation {
    private static final int BATCH_SIZE = 100;
    private final JdbcTemplate jdbc;
    private final SourceRuntimeLifecycle lifecycle;
    private UUID afterAccount;

    @Scheduled(initialDelay = 30_000, fixedDelay = 300_000)
    public synchronized void reconcile() {
        var candidates = jdbc.queryForList(
            "SELECT DISTINCT a.id FROM accounts a JOIN devices d ON d.account_id=a.id " +
                "JOIN data_sources s ON s.device_id=d.id WHERE (a.status<>'ACTIVE' OR d.status<>'ACTIVE') " +
                (afterAccount == null ? "" : "AND a.id>? ") + "ORDER BY a.id LIMIT " + BATCH_SIZE,
            UUID.class, afterAccount == null ? new Object[0] : new Object[] {afterAccount}
        );
        for (UUID account : candidates) {
            try {
                lifecycle.repairAccount(account);
            } catch (RuntimeException unavailable) {
                log.warn("sourceRuntimeReconciliationFailed accountId={} reason={}",
                    account, unavailable.getClass().getSimpleName());
            }
        }
        afterAccount = candidates.size() < BATCH_SIZE ? null : candidates.getLast();
    }
}

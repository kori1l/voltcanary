package com.voltcanary.device.service;

import com.voltcanary.device.repository.AccountRowRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Repair legacy/missed inactive-owner projections in bounded, idempotent batches. */
@Service
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(prefix = "app.kafka", name = "publish-enabled", havingValue = "true")
public class SourceRuntimeReconciliation {

    private static final int BATCH_SIZE = 100;
    private static final long INITIAL_DELAY_MS = 30_000;
    private static final long RECONCILE_DELAY_MS = 300_000;
    private final AccountRowRepository accounts;
    private final SourceRuntimeLifecycle lifecycle;
    private UUID afterAccount;

    @Scheduled(initialDelay = INITIAL_DELAY_MS, fixedDelay = RECONCILE_DELAY_MS)
    public synchronized void reconcile() {
        var candidates = accounts.withInactiveSourceOwner(afterAccount, BATCH_SIZE);
        for (UUID account : candidates) {
            try {
                lifecycle.repairAccount(account);
            } catch (RuntimeException unavailable) {
                log.warn(
                    "sourceRuntimeReconciliationFailed accountId={} reason={}",
                    account,
                    unavailable.getClass().getSimpleName()
                );
            }
        }
        afterAccount = candidates.size() < BATCH_SIZE ? null : candidates.getLast();
    }
}

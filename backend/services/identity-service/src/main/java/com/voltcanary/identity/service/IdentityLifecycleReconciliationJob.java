package com.voltcanary.identity.service;

import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.events.identity.UserStatus;
import com.voltcanary.identity.config.IdentityDownstreamProperties;
import com.voltcanary.identity.domain.User;
import com.voltcanary.identity.repository.UserRepository;
import com.voltcanary.identity.scheduling.SchedulerLockService;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class IdentityLifecycleReconciliationJob {

    private static final String LOCK_NAME = "identity-device-lifecycle-reconciliation";
    private static final int MIN_BATCH_SIZE = 1;
    private static final Duration LOCK_TTL = Duration.ofMinutes(10);

    private final IdentityDownstreamProperties properties;
    private final UserRepository userRepository;
    private final DeviceAccountLifecycleClient deviceAccountLifecycleClient;
    private final IdentityLifecycleOutboxService identityLifecycleOutboxService;
    private final SchedulerLockService schedulerLockService;
    private UUID afterUser;

    @Scheduled(fixedDelayString = "${app.identity.lifecycle-reconciliation.delay:5m}")
    public void reconcileDeviceLifecycle() {
        if (!properties.isDeviceLifecycleReconciliationEnabled()) {
            return;
        }
        if (!schedulerLockService.acquire(LOCK_NAME, LOCK_TTL)) {
            return;
        }
        try {
            reconcileBatch();
        } finally {
            schedulerLockService.release(LOCK_NAME);
        }
    }

    private void reconcileBatch() {
        int batchSize = Math.max(
            MIN_BATCH_SIZE,
            properties.getDeviceLifecycleReconciliationBatchSize()
        );
        List<User> users = userRepository.reconciliationBatch(
            afterUser,
            PageRequest.of(0, batchSize)
        );
        int repaired = 0;
        for (User user : users) {
            try {
                AccountStatus expected = IdentityAccountProjection.status(user.getStatus());
                Optional<AccountStatus> actual = deviceAccountLifecycleClient.findAccountStatus(
                    user.getId()
                );
                boolean missingInactiveProjection =
                    actual.isEmpty() && user.getStatus() != UserStatus.ACTIVE;
                boolean mismatchedProjection = actual.isPresent() && expected != actual.get();
                if (missingInactiveProjection || mismatchedProjection) {
                    identityLifecycleOutboxService.enqueueAccountLifecycle(user);
                    repaired++;
                    log.info(
                        "identityLifecycleDriftRepaired userId={} expectedStatus={} actualStatus={}",
                        user.getId(),
                        expected,
                        actual.map(Enum::name).orElse("MISSING")
                    );
                }
            } catch (RuntimeException unavailable) {
                log.warn(
                    "identityLifecycleReconciliationUnavailable userId={} reasonCode={}",
                    user.getId(),
                    unavailable.getClass().getSimpleName()
                );
            }
        }
        afterUser = users.size() < batchSize ? null : users.getLast().getId();
        log.info(
            "identityLifecycleReconciliationCompleted checked={} repaired={}",
            users.size(),
            repaired
        );
    }
}

package com.voltcanary.identity.service;

import static com.voltcanary.identity.service.DeviceAccountLifecycleClient.MAX_USERS_PER_REQUEST;

import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.events.identity.UserStatus;
import com.voltcanary.common.web.SchedulerLockService;
import com.voltcanary.identity.config.IdentityDownstreamProperties;
import com.voltcanary.identity.domain.User;
import com.voltcanary.identity.repository.UserRepository;
import java.time.Duration;
import java.util.List;
import java.util.Map;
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
    private static final String MISSING_ACCOUNT = "MISSING";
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
        for (int from = 0; from < users.size(); from += MAX_USERS_PER_REQUEST) {
            repaired += reconcile(
                users.subList(from, Math.min(from + MAX_USERS_PER_REQUEST, users.size()))
            );
        }
        afterUser = users.size() < batchSize ? null : users.getLast().getId();
        log.info(
            "identityLifecycleReconciliationCompleted checked={} repaired={}",
            users.size(),
            repaired
        );
    }

    /** A failed lookup leaves its users for the next cycle and does not stop the others. */
    private int reconcile(List<User> users) {
        Map<UUID, AccountStatus> statuses;
        try {
            statuses = deviceAccountLifecycleClient.findAccountStatuses(
                users.stream().map(User::getId).toList()
            );
        } catch (RuntimeException unavailable) {
            log.warn(
                "identityLifecycleReconciliationUnavailable firstUserId={} users={} reasonCode={}",
                users.getFirst().getId(),
                users.size(),
                unavailable.getClass().getSimpleName()
            );
            return 0;
        }
        int repaired = 0;
        for (User user : users) {
            if (repair(user, statuses.get(user.getId()))) {
                repaired++;
            }
        }
        return repaired;
    }

    /** @param actual null when the device service has no account of this user */
    private boolean repair(User user, AccountStatus actual) {
        try {
            AccountStatus expected = IdentityAccountProjection.status(user.getStatus());
            boolean drifted =
                actual == null ? user.getStatus() != UserStatus.ACTIVE : actual != expected;
            if (!drifted) {
                return false;
            }
            identityLifecycleOutboxService.enqueueAccountLifecycle(user);
            log.info(
                "identityLifecycleDriftRepaired userId={} expectedStatus={} actualStatus={}",
                user.getId(),
                expected,
                actual == null ? MISSING_ACCOUNT : actual.name()
            );
            return true;
        } catch (RuntimeException failed) {
            log.warn(
                "identityLifecycleRepairFailed userId={} reasonCode={}",
                user.getId(),
                failed.getClass().getSimpleName()
            );
            return false;
        }
    }
}

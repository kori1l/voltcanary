package com.voltcanary.alert.notification.application;

import com.voltcanary.alert.notification.config.AlertNotificationProperties;
import com.voltcanary.alert.notification.domain.NotificationAttempt;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class NotificationDeliveryWorker {

    private static final long DEFAULT_INITIAL_DELAY_MILLIS = 5000L;
    private static final long DEFAULT_SCAN_INTERVAL_MILLIS = 5000L;

    private final NotificationAttemptService attemptService;
    private final NotificationAttemptLeases leases;
    private final NotificationDelivery delivery;
    private final AlertNotificationProperties properties;
    private final String workerId = "alert-notification-" + UUID.randomUUID();

    @Scheduled(
        initialDelayString = "${app.alert.notifications.initial-delay-ms:" +
            DEFAULT_INITIAL_DELAY_MILLIS +
            "}",
        fixedDelayString = "${app.alert.notifications.scan-interval-ms:" +
            DEFAULT_SCAN_INTERVAL_MILLIS +
            "}"
    )
    public void processScheduled() {
        if (!properties.isWorkerEnabled()) {
            return;
        }
        processAvailable();
    }

    public void processAvailable() {
        if (!properties.isEnabled()) {
            return;
        }
        int limit = properties.getClaimBatchSize();
        for (int index = 0; index < limit; index++) {
            Optional<NotificationAttempt> claimed = leases.claimNext(
                workerId,
                properties.getLeaseDuration(),
                limit
            );
            if (claimed.isEmpty()) {
                return;
            }
            delivery.deliver(claimed.get());
        }
    }

    @Async("alertNotificationExecutor")
    public void processAvailableAsync() {
        processAvailable();
    }

    public NotificationAttempt processAttemptNow(UUID attemptId) {
        Optional<NotificationAttempt> claimed = leases.claimAttempt(
            attemptId,
            workerId,
            properties.getLeaseDuration()
        );
        if (claimed.isPresent()) {
            delivery.deliver(claimed.get());
        }
        return attemptService.get(attemptId);
    }
}

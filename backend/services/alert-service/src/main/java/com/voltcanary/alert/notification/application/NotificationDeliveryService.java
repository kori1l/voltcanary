package com.voltcanary.alert.notification.application;

import com.voltcanary.alert.domain.AlertTypeNames;
import com.voltcanary.alert.notification.config.AlertNotificationProperties;
import com.voltcanary.alert.notification.port.AlertNotificationPort;
import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
@RequiredArgsConstructor
public class NotificationDeliveryService implements AlertNotificationPort {

    private final AlertNotificationProperties properties;
    private final RuleDestinations destinations;
    private final NotificationAttemptService attemptService;
    private final NotificationDeliveryWorker worker;
    private final NotificationEligibility eligibility;

    @Override
    public void alertCreated(AlertNotificationRequest request) {
        dispatch(request);
    }

    @Override
    public void alertEscalated(AlertNotificationRequest request) {
        dispatch(request);
    }

    @Override
    public void alertRecovered(AlertNotificationRequest request) {
        dispatch(request);
    }

    private void dispatch(AlertNotificationRequest request) {
        if (!properties.isEnabled() || request == null || request.accountId() == null) {
            return;
        }
        destinations
            .recipients(request)
            .stream()
            .filter(
                channel ->
                    !AlertTypeNames.CONFIGURABLE_RULE.equals(request.alertType()) ||
                    eligibility.allowsRecipient(channel, request)
            )
            .forEach(channel -> attemptService.createPendingAttempt(request, channel));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        worker.processAvailableAsync();
                    }
                }
            );
            return;
        }
        worker.processAvailableAsync();
    }
}

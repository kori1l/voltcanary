package com.voltcanary.alert.notification.application;

import com.voltcanary.alert.domain.Alert;
import com.voltcanary.alert.domain.AlertTypeNames;
import com.voltcanary.alert.notification.domain.NotificationAttempt;
import com.voltcanary.alert.notification.domain.NotificationChannel;
import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import com.voltcanary.alert.notification.provider.NotificationDeliveryCommand;
import com.voltcanary.alert.repository.AlertRepository;
import com.voltcanary.common.events.alert.AlertStatus;
import java.time.Clock;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Builds the request for an attempt from the alert as it is now. */
@Component
@RequiredArgsConstructor
class NotificationDeliveryRequests {

    private final AlertRepository alertRepository;
    private final NotificationAttemptLeases leases;
    private final NotificationPayloads payloads;
    private final Clock clock;

    NotificationDeliveryCommand command(
        NotificationAttempt attempt,
        NotificationChannel channel,
        AlertNotificationRequest request
    ) {
        return new NotificationDeliveryCommand(
            attempt.getId(),
            channel.getId(),
            channel.getChannelType(),
            attempt.getIdempotencyKey(),
            attempt.getDeliveryEventType(),
            payloads.channelConfig(channel),
            channel.getCredentialsRef(),
            request,
            clock.instant()
        );
    }

    /** Empty when the alert may no longer be delivered; the attempt is closed with the reason. */
    Optional<AlertNotificationRequest> requestFor(
        NotificationAttempt attempt,
        NotificationChannel channel
    ) {
        if (attempt.isTestDelivery()) {
            return Optional.of(
                AlertNotificationRequest.fromTestDelivery(
                    attempt.getAccountId(),
                    channel.getId(),
                    payloads.testSample(attempt),
                    attempt.getIdempotencyKey(),
                    attempt.getCreatedAt()
                )
            );
        }
        Alert alert = alertRepository.findById(attempt.getAlertId()).orElse(null);
        if (alert == null || alert.getAccountId() == null) {
            leases.markFailed(attempt, "ALERT_NOT_FOUND", "Alert is missing or has no account");
            return Optional.empty();
        }
        if (
            !alert.getAccountId().equals(attempt.getAccountId()) ||
            !alert.getAccountId().equals(channel.getAccountId())
        ) {
            leases.markFailed(
                attempt,
                "ALERT_ACCOUNT_CHANGED",
                "Alert and notification accounts differ"
            );
            return Optional.empty();
        }
        if (
            AlertTypeNames.CONFIGURABLE_RULE.equals(alert.getAlertType()) &&
            alert.getStatus() == AlertStatus.RESOLVED
        ) {
            leases.markDisabled(attempt, "Configurable rule alert or channel changed");
            return Optional.empty();
        }
        return Optional.of(
            AlertNotificationRequest.fromDeliveryAttempt(
                alert,
                attempt.getDeliveryEventType(),
                attempt.getIdempotencyKey()
            )
        );
    }
}

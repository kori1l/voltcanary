package com.voltcanary.alert.notification.application;

import com.voltcanary.alert.domain.AlertTypeNames;
import com.voltcanary.alert.notification.domain.NotificationAttempt;
import com.voltcanary.alert.notification.domain.NotificationChannel;
import com.voltcanary.alert.notification.domain.NotificationEventType;
import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import com.voltcanary.alert.notification.provider.NotificationDeliveryResult;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.common.web.UsageDenied;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Decides whether the owner still wants the alert on this channel and whether it may leave. */
@Component
@RequiredArgsConstructor
class NotificationEligibility {

    private final NotificationAttemptService attemptService;
    private final RuleDestinations destinations;
    private final NotificationPreferenceService preferenceService;
    private final NotificationPayloads payloads;
    private final CommercialClient commercial;

    boolean wanted(
        NotificationAttempt attempt,
        NotificationChannel channel,
        AlertNotificationRequest request
    ) {
        if (attempt.isTestDelivery()) {
            return true;
        }
        return (
            !channel.getUpdatedAt().isAfter(attempt.getCreatedAt()) &&
            (request.eventType() != NotificationEventType.ALERT_RECOVERED ||
                attemptService.openingSent(attempt, channel.getUpdatedAt())) &&
            destinations.stillSelected(request, channel.getId()) &&
            allowsRecipient(channel, request) &&
            preferenceService.shouldDeliver(request, channel.getChannelType())
        );
    }

    /** Simulated alerts stay in the product. Without the owner's answer nothing is sent. */
    Optional<NotificationDeliveryResult> originRefusal(
        NotificationAttempt attempt,
        AlertNotificationRequest request
    ) {
        if (attempt.isTestDelivery() || request.deviceId() == null) {
            return Optional.empty();
        }
        try {
            if (!commercial.demonstration(attempt.getAccountId(), request.deviceId())) {
                return Optional.empty();
            }
            return Optional.of(
                NotificationDeliveryResult.disabled(
                    "Demonstration device: external delivery is off"
                )
            );
        } catch (UsageDenied unavailable) {
            return Optional.of(
                NotificationDeliveryResult.retryableFailure(
                    NotificationDeliveryError.DEVICE_OWNER_UNAVAILABLE.name(),
                    "Device owner did not confirm whether the device is real"
                )
            );
        }
    }

    boolean allowsRecipient(NotificationChannel channel, AlertNotificationRequest request) {
        if (!AlertTypeNames.CONFIGURABLE_RULE.equals(request.alertType())) {
            return true;
        }
        return (
            request.ruleId() != null &&
            channel.getAccountId().equals(request.accountId()) &&
            payloads.channelConfig(channel).get("configurableRuleIds") instanceof List<?> rules &&
            rules.contains(request.ruleId())
        );
    }
}

package com.voltcanary.alert.notification.application;

import com.voltcanary.alert.notification.domain.NotificationAttempt;
import com.voltcanary.alert.notification.domain.NotificationChannel;
import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import com.voltcanary.alert.notification.provider.NotificationDeliveryResult;
import com.voltcanary.alert.notification.provider.NotificationProviderRegistry;
import com.voltcanary.alert.notification.repository.NotificationChannelRepository;
import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.common.web.UsageDenied;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** Takes one claimed attempt through the checks to the provider. */
@Component
@RequiredArgsConstructor
@Slf4j
class NotificationDelivery {

    private final NotificationChannelRepository channelRepository;
    private final NotificationAttemptLeases leases;
    private final NotificationDeliveryRequests requests;
    private final NotificationEligibility eligibility;
    private final CommercialClient commercial;
    private final NotificationProviderRegistry providerRegistry;
    private final NotificationDeliveryResults results;

    void deliver(NotificationAttempt attempt) {
        try {
            deliverOwned(attempt);
        } catch (NotificationAttemptLeases.LeaseLost lost) {
            log.info("notificationAttemptLeaseLost attemptId={}", attempt.getId());
        }
    }

    private void deliverOwned(NotificationAttempt attempt) {
        NotificationChannel channel = channelRepository
            .findById(attempt.getChannelId())
            .orElse(null);
        if (channel == null) {
            leases.markFailed(attempt, "CHANNEL_NOT_FOUND", "Notification channel is missing");
            return;
        }
        var request = requests.requestFor(attempt, channel).orElse(null);
        if (request == null) {
            return;
        }
        if (!channel.isEnabled()) {
            leases.markDisabled(attempt, "Notification channel is disabled");
            return;
        }
        if (!eligibility.wanted(attempt, channel, request)) {
            results.suppressed(attempt, channel);
            return;
        }
        var refusal = eligibility.originRefusal(attempt, request);
        if (refusal.isPresent()) {
            results.apply(attempt, channel, refusal.get());
            return;
        }
        try {
            commercial.require(
                Commercial.Request.one(
                    channel.getAccountId(),
                    UUID.randomUUID(),
                    Commercial.Meter.NOTIFICATION
                )
            );
        } catch (UsageDenied denied) {
            leases.markDisabled(attempt, denied.decision().reason().name());
            return;
        }
        results.apply(attempt, channel, send(attempt, channel, request));
    }

    private NotificationDeliveryResult send(
        NotificationAttempt attempt,
        NotificationChannel channel,
        AlertNotificationRequest request
    ) {
        var command = requests.command(attempt, channel, request);
        return providerRegistry
            .find(channel.getChannelType())
            .map(adapter -> adapter.deliver(command))
            .orElseGet(() ->
                NotificationDeliveryResult.permanentFailure(
                    "UNSUPPORTED_CHANNEL_TYPE",
                    "No notification provider adapter registered for " +
                        NotificationDeliveryResults.tag(channel.getChannelType())
                )
            );
    }
}

package com.voltcanary.alert.notification.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.alert.domain.Alert;
import com.voltcanary.alert.domain.AlertStatus;
import com.voltcanary.alert.domain.AlertTypeNames;
import com.voltcanary.alert.notification.config.AlertNotificationProperties;
import com.voltcanary.alert.notification.domain.NotificationAttempt;
import com.voltcanary.alert.notification.domain.NotificationChannel;
import com.voltcanary.alert.notification.domain.NotificationEventType;
import com.voltcanary.alert.notification.domain.NotificationRetryLimits;
import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import com.voltcanary.alert.notification.provider.NotificationDeliveryCommand;
import com.voltcanary.alert.notification.provider.NotificationDeliveryResult;
import com.voltcanary.alert.notification.provider.NotificationProviderRegistry;
import com.voltcanary.alert.notification.repository.NotificationChannelRepository;
import com.voltcanary.alert.repository.AlertRepository;
import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.common.web.UsageDenied;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationDeliveryWorker {

    private static final TypeReference<Map<String, Object>> CONFIG_TYPE = new TypeReference<>() {};

    private final AlertRepository alertRepository;
    private final NotificationChannelRepository channelRepository;
    private static final long DEFAULT_INITIAL_DELAY_MILLIS = 5000L;
    private static final long DEFAULT_SCAN_INTERVAL_MILLIS = 5000L;
    private static final double PERCENT_SCALE = 100.0d;
    private static final String DELIVERY_METRIC_NAME = "alert.notifications.deliveries";
    private static final String CHANNEL_TYPE_TAG = "channelType";
    private static final String STATUS_TAG = "status";

    private final NotificationAttemptService attemptService;
    private final NotificationPreferenceService preferenceService;
    private final AlertNotificationProperties properties;
    private final ObjectMapper objectMapper;
    private final NotificationProviderRegistry providerRegistry;
    private final MeterRegistry meterRegistry;
    private final CommercialClient commercial;
    private final com.voltcanary.alert.service.RuleDestinations destinations;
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
            Optional<NotificationAttempt> claimed = attemptService.claimNext(
                workerId,
                properties.getLeaseDuration(),
                limit
            );
            if (claimed.isEmpty()) {
                return;
            }
            deliver(claimed.get());
        }
    }

    @Async("alertNotificationExecutor")
    public void processAvailableAsync() {
        processAvailable();
    }

    public NotificationAttempt processAttemptNow(UUID attemptId) {
        Optional<NotificationAttempt> claimed = attemptService.claimAttempt(
            attemptId,
            workerId,
            properties.getLeaseDuration()
        );
        if (claimed.isPresent()) {
            deliver(claimed.get());
        }
        return attemptService.get(attemptId);
    }

    private void deliver(NotificationAttempt attempt) {
        try {
            deliverOwned(attempt);
        } catch (NotificationAttemptService.LeaseLost lost) {
            log.info("notificationAttemptLeaseLost attemptId={}", attempt.getId());
        }
    }

    private void deliverOwned(NotificationAttempt attempt) {
        NotificationChannel channel = channelRepository
            .findById(attempt.getChannelId())
            .orElse(null);
        if (channel == null) {
            attemptService.markFailed(
                attempt,
                "CHANNEL_NOT_FOUND",
                "Notification channel is missing"
            );
            return;
        }
        AlertNotificationRequest request = requestFor(attempt, channel);
        if (request == null) {
            return;
        }
        if (!channel.isEnabled()) {
            attemptService.markDisabled(attempt, "Notification channel is disabled");
            return;
        }
        if (
            !isTestDelivery(attempt) &&
            (channel.getUpdatedAt().isAfter(attempt.getCreatedAt()) ||
                (request.eventType() == NotificationEventType.ALERT_RECOVERED &&
                    !attemptService.openingSent(attempt, channel.getUpdatedAt())) ||
                !destinations.stillSelected(request, channel.getId()) ||
                !allowsRecipient(channel, request) ||
                !preferenceService.shouldDeliver(request, channel.getChannelType()))
        ) {
            attemptService.markDisabled(attempt, "Suppressed by notification preferences");
            meterRegistry
                .counter(
                    DELIVERY_METRIC_NAME,
                    CHANNEL_TYPE_TAG,
                    safeChannelType(channel),
                    STATUS_TAG,
                    NotificationDeliveryMetricOutcome.SUPPRESSED.tag()
                )
                .increment();
            return;
        }
        if (!isTestDelivery(attempt) && !realDevice(attempt, channel, request)) return;
        try {
            commercial.require(
                Commercial.Request.one(
                    channel.getAccountId(),
                    UUID.randomUUID(),
                    Commercial.Meter.NOTIFICATION
                )
            );
        } catch (UsageDenied denied) {
            attemptService.markDisabled(attempt, denied.decision().reason().name());
            return;
        }
        NotificationDeliveryResult result = providerRegistry
            .find(channel.getChannelType())
            .map(adapter -> adapter.deliver(command(attempt, channel, request)))
            .orElseGet(() ->
                NotificationDeliveryResult.permanentFailure(
                    "UNSUPPORTED_CHANNEL_TYPE",
                    "No notification provider adapter registered for " + safeChannelType(channel)
                )
            );
        applyResult(attempt, channel, result);
    }

    /** Simulated alerts stay in the product. Without the owner's answer nothing is sent. */
    private boolean realDevice(
        NotificationAttempt attempt,
        NotificationChannel channel,
        AlertNotificationRequest request
    ) {
        if (request.deviceId() == null) return true;
        try {
            if (!commercial.demonstration(attempt.getAccountId(), request.deviceId())) return true;
            applyResult(
                attempt,
                channel,
                NotificationDeliveryResult.disabled("Demonstration device: external delivery is off")
            );
        } catch (UsageDenied unavailable) {
            applyResult(
                attempt,
                channel,
                NotificationDeliveryResult.retryableFailure(
                    NotificationDeliveryError.DEVICE_OWNER_UNAVAILABLE.name(),
                    "Device owner did not confirm whether the device is real"
                )
            );
        }
        return false;
    }

    private NotificationDeliveryCommand command(
        NotificationAttempt attempt,
        NotificationChannel channel,
        AlertNotificationRequest request
    ) {
        return new NotificationDeliveryCommand(
            attempt.getId(),
            channel.getId(),
            safeChannelType(channel),
            attempt.getIdempotencyKey(),
            attempt.getDeliveryEventType(),
            readConfig(channel),
            channel.getCredentialsRef(),
            request
        );
    }

    private void applyResult(
        NotificationAttempt attempt,
        NotificationChannel channel,
        NotificationDeliveryResult result
    ) {
        String channelType = safeChannelType(channel);
        switch (result.status()) {
            case SENT -> {
                attemptService.markSent(
                    attempt,
                    result.providerResponseSummary(),
                    result.providerMessageId()
                );
                meterRegistry
                    .counter(
                        DELIVERY_METRIC_NAME,
                        CHANNEL_TYPE_TAG,
                        channelType,
                        STATUS_TAG,
                        NotificationDeliveryMetricOutcome.SENT.tag()
                    )
                    .increment();
            }
            case DISABLED -> {
                attemptService.markDisabled(attempt, result.providerResponseSummary());
                meterRegistry
                    .counter(
                        DELIVERY_METRIC_NAME,
                        CHANNEL_TYPE_TAG,
                        channelType,
                        STATUS_TAG,
                        NotificationDeliveryMetricOutcome.DISABLED.tag()
                    )
                    .increment();
            }
            case RETRYABLE_FAILURE -> {
                if (canRetry(attempt)) {
                    markRetrying(attempt, result.errorCode(), result.providerResponseSummary());
                    return;
                }
                markFailed(attempt, channel, result);
            }
            case PERMANENT_FAILURE -> markFailed(attempt, channel, result);
        }
    }

    private void markFailed(
        NotificationAttempt attempt,
        NotificationChannel channel,
        NotificationDeliveryResult result
    ) {
        boolean retryExhausted =
            result.retryable() && attempt.getRetryCount() + 1 >= effectiveMaxAttempts(attempt);
        attemptService.markFailed(
            attempt,
            result.errorCode(),
            result.providerResponseSummary(),
            retryExhausted
        );
        meterRegistry
            .counter(
                DELIVERY_METRIC_NAME,
                CHANNEL_TYPE_TAG,
                safeChannelType(channel),
                STATUS_TAG,
                NotificationDeliveryMetricOutcome.FAILED.tag()
            )
            .increment();
        log.warn(
            "alertNotificationDeliveryFailed alertId={} channelId={} channelType={} reason={}",
            attempt.getAlertId(),
            channel.getId(),
            safeChannelType(channel),
            result.errorCode()
        );
    }

    private Map<String, Object> readConfig(NotificationChannel channel) {
        try {
            return objectMapper.readValue(
                channel.getConfigJson() == null || channel.getConfigJson().isBlank()
                    ? "{}"
                    : channel.getConfigJson(),
                CONFIG_TYPE
            );
        } catch (JsonProcessingException exception) {
            return Map.of();
        }
    }

    boolean allowsRecipient(NotificationChannel channel, AlertNotificationRequest request) {
        if (!AlertTypeNames.CONFIGURABLE_RULE.equals(request.alertType())) return true;
        return (
            request.ruleId() != null &&
            channel.getAccountId().equals(request.accountId()) &&
            readConfig(channel).get("configurableRuleIds") instanceof List<?> rules &&
            rules.contains(request.ruleId())
        );
    }

    private AlertNotificationRequest requestFor(
        NotificationAttempt attempt,
        NotificationChannel channel
    ) {
        if (isTestDelivery(attempt)) {
            return AlertNotificationRequest.fromTestDelivery(
                attempt.getAccountId(),
                channel.getId(),
                readAttemptPayload(attempt),
                attempt.getIdempotencyKey(),
                attempt.getCreatedAt()
            );
        }
        Alert alert = alertRepository.findById(attempt.getAlertId()).orElse(null);
        if (alert == null || alert.getAccountId() == null) {
            attemptService.markFailed(
                attempt,
                "ALERT_NOT_FOUND",
                "Alert is missing or has no account"
            );
            return null;
        }
        if (
            !alert.getAccountId().equals(attempt.getAccountId()) ||
            !alert.getAccountId().equals(channel.getAccountId())
        ) {
            attemptService.markFailed(
                attempt,
                "ALERT_ACCOUNT_CHANGED",
                "Alert and notification accounts differ"
            );
            return null;
        }
        if (
            AlertTypeNames.CONFIGURABLE_RULE.equals(alert.getAlertType()) &&
            alert.getStatus() == AlertStatus.RESOLVED
        ) {
            attemptService.markDisabled(attempt, "Configurable rule alert or channel changed");
            return null;
        }
        return AlertNotificationRequest.fromDeliveryAttempt(
            alert,
            attempt.getDeliveryEventType(),
            attempt.getIdempotencyKey()
        );
    }

    private Map<String, Object> readAttemptPayload(NotificationAttempt attempt) {
        try {
            return objectMapper.readValue(
                attempt.getRequestPayloadJson() == null || attempt.getRequestPayloadJson().isBlank()
                    ? "{}"
                    : attempt.getRequestPayloadJson(),
                CONFIG_TYPE
            );
        } catch (JsonProcessingException exception) {
            return Map.of();
        }
    }

    private boolean isTestDelivery(NotificationAttempt attempt) {
        return attempt.getDeliveryEventType() == NotificationEventType.NOTIFICATION_TEST;
    }

    private String safeChannelType(NotificationChannel channel) {
        return channel.getChannelType() == null || channel.getChannelType().isBlank()
            ? "UNKNOWN"
            : channel.getChannelType();
    }

    private boolean canRetry(NotificationAttempt attempt) {
        return attempt.getRetryCount() + 1 < effectiveMaxAttempts(attempt);
    }

    private void markRetrying(
        NotificationAttempt attempt,
        String errorCode,
        String providerResponseSummary
    ) {
        Instant nextAttemptAt = Instant.now().plus(retryDelay(attempt.getRetryCount() + 1));
        attemptService.markRetrying(attempt, errorCode, providerResponseSummary, nextAttemptAt);
        meterRegistry
            .counter(
                DELIVERY_METRIC_NAME,
                CHANNEL_TYPE_TAG,
                attempt.getChannelType(),
                STATUS_TAG,
                NotificationDeliveryMetricOutcome.RETRYING.tag()
            )
            .increment();
    }

    private int effectiveMaxAttempts(NotificationAttempt attempt) {
        return attempt.getMaxAttempts() <= NotificationRetryLimits.UNCONFIGURED_MAX_ATTEMPTS
            ? properties.getMaxAttempts()
            : attempt.getMaxAttempts();
    }

    Duration retryDelay(int retryNumber) {
        long initialMillis = Math.max(
            NotificationRetryLimits.MIN_DELAY_MILLIS,
            properties.getRetryInterval().toMillis()
        );
        long maxMillis = Math.max(initialMillis, properties.getMaxRetryDelay().toMillis());
        double scaled =
            initialMillis *
            Math.pow(
                properties.getRetryMultiplier(),
                Math.max(0, retryNumber - NotificationRetryLimits.FIRST_RETRY_NUMBER)
            );
        long capped = Math.min(
            maxMillis,
            Math.max(NotificationRetryLimits.MIN_DELAY_MILLIS, Math.round(scaled))
        );
        double jitterPercent = properties.getRetryJitterPercent();
        if (capped == 0L || jitterPercent <= 0.0d) {
            return Duration.ofMillis(capped);
        }
        double range = Math.min(PERCENT_SCALE, jitterPercent) / PERCENT_SCALE;
        double factor = ThreadLocalRandom.current().nextDouble(1.0d - range, 1.0d + range);
        return Duration.ofMillis(
            Math.min(
                maxMillis,
                Math.max(NotificationRetryLimits.MIN_DELAY_MILLIS, Math.round(capped * factor))
            )
        );
    }
}

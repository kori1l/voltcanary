package com.voltcanary.alert.notification.application;

import com.voltcanary.alert.notification.config.AlertNotificationProperties;
import com.voltcanary.alert.notification.domain.NotificationAttempt;
import com.voltcanary.alert.notification.domain.NotificationChannel;
import com.voltcanary.alert.notification.domain.NotificationChannelType;
import com.voltcanary.alert.notification.domain.NotificationRetryLimits;
import com.voltcanary.alert.notification.provider.NotificationDeliveryResult;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** Records how a delivery ended: the state of the attempt, the next retry and the counter. */
@Component
@RequiredArgsConstructor
@Slf4j
class NotificationDeliveryResults {

    private static final double PERCENT_SCALE = 100.0d;
    private static final String DELIVERY_METRIC_NAME = "alert.notifications.deliveries";
    private static final String UNKNOWN_CHANNEL_TYPE = "UNKNOWN";

    private final NotificationAttemptLeases leases;
    private final AlertNotificationProperties properties;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    void suppressed(NotificationAttempt attempt, NotificationChannel channel) {
        leases.markDisabled(attempt, "Suppressed by notification preferences");
        count(channel.getChannelType(), NotificationDeliveryMetricOutcome.SUPPRESSED);
    }

    void apply(
        NotificationAttempt attempt,
        NotificationChannel channel,
        NotificationDeliveryResult result
    ) {
        switch (result.status()) {
            case SENT -> {
                leases.markSent(
                    attempt,
                    result.providerResponseSummary(),
                    result.providerMessageId()
                );
                count(channel.getChannelType(), NotificationDeliveryMetricOutcome.SENT);
            }
            case DISABLED -> {
                leases.markDisabled(attempt, result.providerResponseSummary());
                count(channel.getChannelType(), NotificationDeliveryMetricOutcome.DISABLED);
            }
            case RETRYABLE_FAILURE -> {
                if (canRetry(attempt)) {
                    retry(attempt, result);
                } else {
                    fail(attempt, channel, result);
                }
            }
            case PERMANENT_FAILURE -> fail(attempt, channel, result);
        }
    }

    private void fail(
        NotificationAttempt attempt,
        NotificationChannel channel,
        NotificationDeliveryResult result
    ) {
        leases.markFailed(
            attempt,
            result.errorCode(),
            result.providerResponseSummary(),
            result.retryable() && !canRetry(attempt)
        );
        count(channel.getChannelType(), NotificationDeliveryMetricOutcome.FAILED);
        log.warn(
            "alertNotificationDeliveryFailed alertId={} channelId={} channelType={} reason={}",
            attempt.getAlertId(),
            channel.getId(),
            tag(channel.getChannelType()),
            result.errorCode()
        );
    }

    private void retry(NotificationAttempt attempt, NotificationDeliveryResult result) {
        leases.markRetrying(
            attempt,
            result.errorCode(),
            result.providerResponseSummary(),
            clock.instant().plus(retryDelay(attempt.getRetryCount() + 1))
        );
        count(attempt.getChannelType(), NotificationDeliveryMetricOutcome.RETRYING);
    }

    private void count(NotificationChannelType type, NotificationDeliveryMetricOutcome outcome) {
        meterRegistry
            .counter(DELIVERY_METRIC_NAME, "channelType", tag(type), "status", outcome.tag())
            .increment();
    }

    static String tag(NotificationChannelType type) {
        return type == null ? UNKNOWN_CHANNEL_TYPE : type.name();
    }

    private boolean canRetry(NotificationAttempt attempt) {
        return attempt.getRetryCount() + 1 < effectiveMaxAttempts(attempt);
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

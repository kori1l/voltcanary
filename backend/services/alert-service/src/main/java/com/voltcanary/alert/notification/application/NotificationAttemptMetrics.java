package com.voltcanary.alert.notification.application;

import com.voltcanary.alert.notification.domain.NotificationAttempt;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Counts every status that an attempt is stored with. */
@Component
@RequiredArgsConstructor
class NotificationAttemptMetrics {

    private final MeterRegistry meterRegistry;

    void recorded(NotificationAttempt attempt) {
        meterRegistry
            .counter(
                "alert.notifications.attempts",
                "status",
                attempt.getStatus().name(),
                "channelType",
                attempt.getChannelType().name()
            )
            .increment();
    }
}

package com.voltcanary.alert.consumer;

import com.voltcanary.alert.service.AlertAccessService;
import com.voltcanary.alert.service.ThresholdTransitions;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.kafka", name = "consume-enabled", havingValue = "true")
public class ThresholdWindowConsumer {
    private final AlertAccessService access;
    private final ThresholdTransitions transitions;

    @KafkaListener(
        topics = ThresholdWindowEvent.TOPIC,
        groupId = "${spring.kafka.consumer.group-id}",
        containerFactory = "thresholdWindowFactory"
    )
    public void consume(ThresholdWindowEvent window) {
        var account = access.resolveDeviceAccountId(window.deviceId(), window.eventId().toString());
        transitions.apply(window, account);
    }
}

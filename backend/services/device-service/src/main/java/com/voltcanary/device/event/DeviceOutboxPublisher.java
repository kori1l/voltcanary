package com.voltcanary.device.event;

import com.voltcanary.common.web.JdbcOutboxPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
    name = "app.kafka.publish-enabled",
    havingValue = "true",
    matchIfMissing = true
)
@RequiredArgsConstructor
public class DeviceOutboxPublisher {

    private final JdbcOutboxPublisher outbox;

    @Scheduled(fixedDelayString = "${app.device.outbox.publish-delay:5s}")
    public void publishPending() {
        outbox.publishPending();
    }
}

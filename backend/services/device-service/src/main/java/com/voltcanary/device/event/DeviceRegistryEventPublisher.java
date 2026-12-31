package com.voltcanary.device.event;

import com.voltcanary.common.events.device.DeviceRegistryChangedEvent;
import com.voltcanary.device.settings.DeviceKafkaProperties;
import java.time.Clock;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class DeviceRegistryEventPublisher {

    private static final String TOPIC = "device-registry.changed.v1";
    private static final String VERSION = "v1";

    private final DeviceOutboxService outboxService;
    private final boolean publishEnabled;
    private final Clock clock;

    public DeviceRegistryEventPublisher(
        DeviceOutboxService outboxService,
        DeviceKafkaProperties kafkaProperties,
        Clock clock
    ) {
        this.outboxService = outboxService;
        this.publishEnabled = kafkaProperties.isPublishEnabled();
        this.clock = clock;
    }

    public void publish(
        RegistryResource resource,
        RegistryAction action,
        UUID accountId,
        UUID deviceId,
        UUID resourceId,
        String status
    ) {
        if (!publishEnabled) {
            return;
        }
        DeviceRegistryChangedEvent event = new DeviceRegistryChangedEvent(
            UUID.randomUUID(),
            VERSION,
            resource.name(),
            action.name(),
            accountId,
            deviceId,
            resourceId,
            status,
            clock.instant(),
            null,
            "device-service"
        );
        String key = accountId == null ? resourceId.toString() : accountId.toString();
        log.info(
            "Publishing {} resourceType={} action={} accountId={} deviceId={} resourceId={}",
            TOPIC,
            resource,
            action,
            accountId,
            deviceId,
            resourceId
        );
        outboxService.enqueue(event.eventId().toString(), TOPIC, key, event);
    }
}

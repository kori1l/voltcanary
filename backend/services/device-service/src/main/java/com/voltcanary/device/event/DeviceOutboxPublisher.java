package com.voltcanary.device.event;

import com.voltcanary.common.web.EventOutboxPolicy;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@ConditionalOnProperty(
    name = "app.kafka.publish-enabled",
    havingValue = "true",
    matchIfMissing = true
)
@Slf4j
public class DeviceOutboxPublisher {

    private final com.voltcanary.common.web.JdbcOutboxPublisher publisher;

    public DeviceOutboxPublisher(
        JdbcTemplate jdbcTemplate,
        TransactionTemplate transactionTemplate,
        @Qualifier("deviceStringKafkaTemplate") KafkaTemplate<String, String> kafkaTemplate,
        MeterRegistry meterRegistry
    ) {
        this.publisher = new com.voltcanary.common.web.JdbcOutboxPublisher(
            jdbcTemplate,
            transactionTemplate,
            "device_event_outbox",
            (topic, key, payload) ->
                kafkaTemplate
                    .send(topic, key, payload)
                    .get(EventOutboxPolicy.SEND_TIMEOUT.toSeconds(), TimeUnit.SECONDS),
            (topic, outcome) ->
                meterRegistry
                    .counter("device.events.published", "topic", topic, "status", outcome.tag())
                    .increment(),
            (event, failure) ->
                log.warn(
                    "deviceOutboxPublishFailed outboxId={} topic={} reasonCode={}",
                    event.id(),
                    event.topic(),
                    failure.getClass().getSimpleName()
                )
        );
    }

    @Scheduled(fixedDelayString = "${app.device.outbox.publish-delay:5s}")
    public void publishPending() {
        publisher.publishPending();
    }
}

package com.voltcanary.telemetry.producer;

import com.voltcanary.common.web.EventOutboxPolicy;
import com.voltcanary.common.web.JdbcOutboxPublisher;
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
public class TelemetryOutboxPublisher {

    private final JdbcOutboxPublisher publisher;

    public TelemetryOutboxPublisher(
        JdbcTemplate jdbcTemplate,
        TransactionTemplate transactionTemplate,
        @Qualifier("telemetryStringKafkaTemplate") KafkaTemplate<String, String> kafkaTemplate,
        MeterRegistry meterRegistry
    ) {
        this.publisher = new JdbcOutboxPublisher(
            jdbcTemplate,
            transactionTemplate,
            "telemetry_event_outbox",
            (topic, key, payload) ->
                kafkaTemplate
                    .send(topic, key, payload)
                    .get(EventOutboxPolicy.SEND_TIMEOUT.toSeconds(), TimeUnit.SECONDS),
            (topic, outcome) ->
                meterRegistry
                    .counter("telemetry.events.published", "topic", topic, "status", outcome.tag())
                    .increment(),
            (event, failure) ->
                log.warn(
                    "telemetryOutboxPublishFailed outboxId={} topic={} reasonCode={}",
                    event.id(),
                    event.topic(),
                    failure.getClass().getSimpleName()
                )
        );
    }

    @Scheduled(fixedDelayString = "${app.telemetry.outbox.publish-delay:5s}")
    public void publishPending() {
        publisher.publishPending();
    }
}

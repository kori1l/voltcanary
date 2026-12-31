package com.voltcanary.analytics.producer;

import com.voltcanary.analytics.config.AnalyticsKafkaProperties;
import com.voltcanary.common.web.EventOutboxPolicy;
import com.voltcanary.common.web.JdbcOutboxPublisher;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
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
public class AnalyticsOutboxPublisher {

    private final JdbcOutboxPublisher publisher;
    private final boolean publishEnabled;

    public AnalyticsOutboxPublisher(
        JdbcTemplate jdbcTemplate,
        TransactionTemplate transactionTemplate,
        KafkaTemplate<String, String> kafkaTemplate,
        AnalyticsKafkaProperties kafkaProperties,
        MeterRegistry meterRegistry
    ) {
        this.publishEnabled = kafkaProperties.isPublishEnabled();

        this.publisher = new JdbcOutboxPublisher(
            jdbcTemplate,
            transactionTemplate,
            "analytics_event_outbox",
            (topic, key, payload) ->
                kafkaTemplate
                    .send(topic, key, payload)
                    .get(EventOutboxPolicy.SEND_TIMEOUT.toSeconds(), TimeUnit.SECONDS),
            (topic, outcome) ->
                meterRegistry
                    .counter("analytics.events.published", "topic", topic, "status", outcome.tag())
                    .increment(),
            (event, failure) ->
                log.warn(
                    "analyticsOutboxPublishFailed outboxId={} topic={} reasonCode={}",
                    event.id(),
                    event.topic(),
                    failure.getClass().getSimpleName()
                )
        );
    }

    @Scheduled(fixedDelayString = "${app.analytics.outbox.publish-delay:5s}")
    public void publishPending() {
        if (!publishEnabled) {
            return;
        }
        publisher.publishPending();
    }
}

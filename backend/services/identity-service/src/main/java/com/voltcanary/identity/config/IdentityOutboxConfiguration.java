package com.voltcanary.identity.config;

import com.voltcanary.common.web.EventOutboxPolicy;
import com.voltcanary.common.web.JdbcOutboxPublisher;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Connects the shared outbox reader with the table and the Kafka producer of this service. */
@Slf4j
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(
    name = "app.kafka.publish-enabled",
    havingValue = "true",
    matchIfMissing = true
)
public class IdentityOutboxConfiguration {

    private static final String TABLE = "identity_event_outbox";

    @Bean
    JdbcOutboxPublisher identityOutbox(
        JdbcTemplate jdbcTemplate,
        TransactionTemplate transactionTemplate,
        @Qualifier("identityStringKafkaTemplate") KafkaTemplate<String, String> kafkaTemplate,
        MeterRegistry meterRegistry
    ) {
        return new JdbcOutboxPublisher(
            jdbcTemplate,
            transactionTemplate,
            TABLE,
            (topic, key, payload) ->
                kafkaTemplate
                    .send(topic, key, payload)
                    .get(EventOutboxPolicy.SEND_TIMEOUT.toSeconds(), TimeUnit.SECONDS),
            (topic, outcome) ->
                meterRegistry
                    .counter("identity.events.published", "topic", topic, "status", outcome.tag())
                    .increment(),
            (event, failure) ->
                log.warn(
                    "identityOutboxPublishFailed outboxId={} topic={} reasonCode={}",
                    event.id(),
                    event.topic(),
                    failure.getClass().getSimpleName()
                )
        );
    }
}

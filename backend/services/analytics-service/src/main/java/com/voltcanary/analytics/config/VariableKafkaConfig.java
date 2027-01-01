package com.voltcanary.analytics.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
public class VariableKafkaConfig {

    @Bean
    ConcurrentKafkaListenerContainerFactory<String, String> variableKafkaListenerContainerFactory(
        KafkaProperties kafka,
        @Qualifier("analyticsStringKafkaTemplate") KafkaTemplate<String, String> template
    ) {
        Map<String, Object> properties = kafka.buildConsumerProperties();
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(new DefaultKafkaConsumerFactory<>(properties));
        var recoverer = new DeadLetterPublishingRecoverer(template, (record, exception) ->
            new TopicPartition("analytics.variable-measurements.dlq.v1", record.partition())
        );
        recoverer.setFailIfSendResultIsError(true);
        var errors = new DefaultErrorHandler(recoverer, new FixedBackOff(1000, 2));
        errors.setBackOffFunction((record, exception) -> {
            Throwable cause = exception;
            while (cause.getCause() != null) {
                cause = cause.getCause();
            }
            return cause instanceof IllegalArgumentException ||
                cause instanceof JsonProcessingException
                ? new FixedBackOff(1000, 2)
                : new FixedBackOff(5000, FixedBackOff.UNLIMITED_ATTEMPTS);
        });
        factory.setCommonErrorHandler(errors);
        return factory;
    }
}

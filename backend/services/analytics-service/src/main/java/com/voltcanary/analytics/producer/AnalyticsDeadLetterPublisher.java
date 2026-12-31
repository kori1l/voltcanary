package com.voltcanary.analytics.producer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.analytics.config.AnalyticsDlqProperties;
import com.voltcanary.analytics.config.AnalyticsKafkaProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
public class AnalyticsDeadLetterPublisher {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final String topic;
    private final boolean publishEnabled;
    private final Clock clock;

    public AnalyticsDeadLetterPublisher(
        KafkaTemplate<String, String> kafkaTemplate,
        ObjectMapper objectMapper,
        AnalyticsDlqProperties dlqProperties,
        AnalyticsKafkaProperties kafkaProperties,
        Clock clock
    ) {
        this.clock = clock;
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.topic = dlqProperties.getTopic();
        this.publishEnabled = kafkaProperties.isPublishEnabled();
    }

    public void publish(
        String deadLetterId,
        String sourceTopic,
        String originalPayload,
        String reason
    ) {
        if (!publishEnabled) {
            throw new IllegalStateException("Analytics DLQ publication is disabled");
        }
        try {
            kafkaTemplate
                .send(
                    topic,
                    deadLetterId,
                    writeJson(
                        Map.of(
                            "deadLetterId",
                            deadLetterId,
                            "sourceTopic",
                            sourceTopic,
                            "reason",
                            reason,
                            "originalPayload",
                            originalPayload == null ? "" : originalPayload,
                            "failedAt",
                            clock.instant().toString()
                        )
                    )
                )
                .get(10, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(
                "Analytics DLQ acknowledgement interrupted",
                interrupted
            );
        } catch (Exception unavailable) {
            throw new IllegalStateException(
                "Analytics DLQ acknowledgement unavailable",
                unavailable
            );
        }
    }

    private String writeJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Failed to write analytics DLQ payload", exception);
        }
    }
}

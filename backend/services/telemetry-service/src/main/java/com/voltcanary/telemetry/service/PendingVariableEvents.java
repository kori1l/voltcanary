package com.voltcanary.telemetry.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.events.telemetry.TelemetryReceivedEvent;
import com.voltcanary.telemetry.config.VariableProcessingProperties;
import com.voltcanary.telemetry.producer.TelemetryDeadLetterPublisher;
import com.voltcanary.telemetry.variable.ConfiguredTelemetryStore;
import com.voltcanary.telemetry.variable.domain.PendingVariableEventStatus;
import com.voltcanary.telemetry.variable.domain.VariableParkingReason;
import com.voltcanary.telemetry.variable.domain.VariablePendingPolicy;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@RequiredArgsConstructor
public class PendingVariableEvents {

    private final ConfiguredTelemetryStore store;
    private final ObjectMapper mapper;
    private final ConfiguredTelemetryHandler handler;
    private final TelemetryDeadLetterPublisher deadLetters;
    private final VariableProcessingProperties properties;
    private final TransactionTemplate transactions;

    @Scheduled(
        fixedDelay = VariablePendingPolicy.RETRY_INTERVAL_MILLIS,
        initialDelay = VariablePendingPolicy.RETRY_INTERVAL_MILLIS
    )
    public void retryPending() {
        if (!properties.isEnabled()) {
            return;
        }
        for (UUID id : store.pending(VariablePendingPolicy.RETRY_BATCH_ROWS)) {
            try {
                transactions.executeWithoutResult(status -> {
                    var parked = store.lockParked(id);
                    if (
                        parked.isEmpty() ||
                        parked.get().status() != PendingVariableEventStatus.PENDING
                    ) {
                        return;
                    }
                    TelemetryReceivedEvent event = decode(parked.get().payload());
                    if (parked.get().attempts() >= VariablePendingPolicy.MAX_ATTEMPTS) {
                        deadLetters.publish(
                            event,
                            VariablePendingPolicy.DEAD_LETTER_CLASSIFICATION,
                            List.of(VariableParkingReason.BUNDLE_UNAVAILABLE.name())
                        );
                        store.deadLettered(id);
                        return;
                    }
                    handler.process(event);
                    store.attempted(id);
                });
            } catch (RuntimeException failure) {
                LoggerFactory.getLogger(getClass()).warn(
                    "Pending variable event retry failed eventId={} cause={}",
                    id,
                    failure.getClass().getSimpleName()
                );
            }
        }
    }

    private TelemetryReceivedEvent decode(String json) {
        try {
            return mapper.readValue(json, TelemetryReceivedEvent.class);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Invalid parked event", failure);
        }
    }
}

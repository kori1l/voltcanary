package com.voltcanary.ingestion.mqtt;

import com.voltcanary.ingestion.config.IngestionProperties;
import com.voltcanary.ingestion.ingress.IngressOrchestrator;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "app.ingestion.mqtt", name = "enabled", havingValue = "true")
@RequiredArgsConstructor
class MqttConnections {

    private static final String DEFAULT_BROKER = "default";
    private final IngressOrchestrator orchestrator;
    private final MeterRegistry registry;
    private final IngestionProperties properties;
    private final List<MqttIngress> sessions = new ArrayList<>();

    @PostConstruct
    void start() throws Exception {
        var mqtt = properties.getMqtt();
        var brokers = mqtt.getBrokers();
        if (brokers.isEmpty()) {
            brokers = Map.of(DEFAULT_BROKER, mqtt);
        } else {
            validateScopes(brokers);
        }
        try {
            for (var broker : brokers.entrySet()) {
                var session = new MqttIngress(
                    orchestrator,
                    registry,
                    broker.getValue(),
                    broker.getKey()
                );
                sessions.add(session);
                session.start();
            }
        } catch (Exception failure) {
            try {
                stop();
            } catch (Exception cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private static void validateScopes(Map<String, IngestionProperties.MqttBroker> brokers) {
        var owners = new HashSet<String>();
        var clients = new HashSet<String>();
        for (var broker : brokers.values()) {
            if (
                broker.getAccountId() == null ||
                broker.getSourceIds().isEmpty() ||
                !clients.add(broker.getClientId())
            ) {
                throw new IllegalArgumentException("MQTT broker scope");
            }
            for (var source : broker.getSourceIds()) {
                if (source.isBlank() || !owners.add(source)) {
                    throw new IllegalArgumentException("MQTT source ownership");
                }
            }
        }
    }

    @PreDestroy
    void stop() throws Exception {
        Exception failure = null;
        for (var session : sessions) {
            try {
                session.stop();
            } catch (Exception problem) {
                if (failure == null) {
                    failure = problem;
                } else {
                    failure.addSuppressed(problem);
                }
            }
        }
        sessions.clear();
        if (failure != null) {
            throw failure;
        }
    }
}

package com.voltcanary.ingestion.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.ingestion.adapter.mqtt.MqttPayloadMapper;
import com.voltcanary.ingestion.adapter.mqtt.MqttTelemetryAdapter;
import com.voltcanary.ingestion.adapter.mqtt.MqttTopicResolver;
import com.voltcanary.ingestion.adapter.registry.DefaultIngestionAdapterRegistry;
import com.voltcanary.ingestion.adapter.registry.RegistryBackedTelemetryIngressDispatcher;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.config.IngestionProperties;
import com.voltcanary.ingestion.config.IngestionProperties.MqttBroker;
import com.voltcanary.ingestion.ingress.IngressOrchestrator;
import com.voltcanary.ingestion.mqtt.MqttIngress.Outcome;
import com.voltcanary.ingestion.pipeline.IngestionResult;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(SecureMqttIT.TEST_SECONDS)
class SecureMqttIT {

    static final int TEST_SECONDS = 60;
    private static final int DELIVERY_SECONDS = 12;
    private static final int QOS = 1;
    private static final Duration RETRY = Duration.ofSeconds(1);
    private static final Duration PROBE = Duration.ofMillis(50);
    private static final Duration SHUTDOWN_LIMIT = Duration.ofSeconds(8);
    private static final String SUBSCRIBED = "voltcanary.ingestion.mqtt.subscribed";
    private static final String MESSAGES = "voltcanary.ingestion.mqtt.messages";
    private static final String EAST = "east";
    private static final String WEST = "west";
    private static final String DENIED = "denied";
    private static final byte[] PAYLOAD = """
    {"timestamp":"2026-01-01T00:00:00Z","metrics":{"activePowerW":301}}
    """.getBytes(StandardCharsets.UTF_8);

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final IngestionProperties properties = new IngestionProperties();
    private final LinkedBlockingQueue<IncomingTelemetryMessage> accepted =
        new LinkedBlockingQueue<>();
    private final AtomicBoolean transientFailure = new AtomicBoolean(true);

    private MqttConnections connections() {
        var adapter = new MqttTelemetryAdapter(
            new MqttTopicResolver(),
            new MqttPayloadMapper(new ObjectMapper(), Clock.systemUTC())
        );
        var dispatcher = new RegistryBackedTelemetryIngressDispatcher(
            new DefaultIngestionAdapterRegistry(List.of(adapter))
        );
        var orchestrator = new IngressOrchestrator(
            message -> {
                if (EAST.equals(message.sourceId()) && transientFailure.getAndSet(false)) {
                    throw new IllegalStateException("fixture publication unavailable");
                }
                accepted.add(message);
                return new IngestionResult(IngestionResult.Outcome.ACCEPTED, UUID.randomUUID());
            },
            dispatcher,
            properties,
            registry
        );
        return new MqttConnections(orchestrator, registry, properties);
    }

    private MqttBroker broker(String id, String url) {
        var settings = new MqttBroker();
        settings.setClientId(id);
        settings.setBrokerUrl(url);
        settings.setAccountId(UUID.randomUUID());
        settings.setSourceIds(Set.of(id));
        settings.setReconnectInterval(RETRY);
        if (!DENIED.equals(id)) {
            var folder = Path.of(System.getenv("VC_MQTT_DIR"), id);
            settings.setClientCertificate(folder.resolve("cert.pem"));
            settings.setPrivateKey(folder.resolve("key.pem"));
            settings.setTrustList(folder.resolve("broker/ca.pem"));
        }
        return settings;
    }

    private static void publish(
        MqttBroker target,
        String source,
        boolean retained
    ) throws Exception {
        var options = new MqttConnectOptions();
        MqttTls.configure(target, options);
        try (
            var publisher = new MqttClient(
                target.getBrokerUrl(),
                UUID.randomUUID().toString(),
                new MemoryPersistence()
            )
        ) {
            publisher.connect(options);
            try {
                publisher.publish(
                    "voltcanary/sources/" + source + "/telemetry",
                    PAYLOAD,
                    QOS,
                    retained
                );
            } finally {
                publisher.disconnect();
            }
        }
    }

    private boolean counted(String broker, Outcome outcome) {
        var metric = registry
            .find(MESSAGES)
            .tags("broker", broker, "outcome", outcome.name().toLowerCase(Locale.ROOT))
            .counter();
        return metric != null && metric.count() >= 1;
    }

    private boolean ready(String broker) {
        return registry.get(SUBSCRIBED).tag("broker", broker).gauge().value() == 1;
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(DELIVERY_SECONDS);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(PROBE);
        }
        assertThat(condition.getAsBoolean()).isTrue();
    }

    @Test
    void isolatesBrokersAndRedeliversAfterCallbackFailure() throws Exception {
        var east = broker(EAST, System.getenv("VC_MQTT_EAST"));
        var west = broker(WEST, System.getenv("VC_MQTT_WEST"));
        var denied = broker(DENIED, System.getenv("VC_MQTT_DENIED"));
        properties.getMqtt().setBrokers(Map.of(EAST, east, WEST, west, DENIED, denied));
        publish(east, EAST, true);
        var connections = connections();
        try {
            connections.start();
            await(
                () -> ready(EAST) && ready(WEST) && counted(DENIED, Outcome.SUBSCRIPTION_FAILURE)
            );
            assertThat(ready(DENIED)).isFalse();
            await(() -> counted(EAST, Outcome.RETAINED_IGNORED));
            publish(east, WEST, false);
            await(() -> counted(EAST, Outcome.OUT_OF_SCOPE));
            assertThat(accepted).isEmpty();
            publish(east, EAST, false);
            await(() -> counted(EAST, Outcome.RETRY));
            publish(west, WEST, false);
            var deliveries = List.of(
                accepted.poll(DELIVERY_SECONDS, TimeUnit.SECONDS),
                accepted.poll(DELIVERY_SECONDS, TimeUnit.SECONDS)
            );
            assertThat(deliveries)
                .extracting(IncomingTelemetryMessage::accountId)
                .containsExactlyInAnyOrder(east.getAccountId(), west.getAccountId());
            for (var message : deliveries) {
                assertThat(message.accountId()).isEqualTo(
                    properties.getMqtt().getBrokers().get(message.sourceId()).getAccountId()
                );
            }
            await(
                () ->
                    ready(EAST) &&
                    counted(EAST, Outcome.ACCEPTED) &&
                    counted(WEST, Outcome.ACCEPTED)
            );
            assertThat(accepted).isEmpty();
            var retained = registry
                .get(MESSAGES)
                .tags("broker", EAST, "outcome", "retained_ignored")
                .counter();
            var reconnects = registry
                .get(MESSAGES)
                .tags("broker", EAST, "outcome", "broker_reconnect")
                .counter();
            double beforeRestart = retained.count();
            double previousDisconnects = reconnects.count();
            var controls = Path.of(System.getenv("VC_MQTT_DIR"));
            Files.createFile(controls.resolve("restart-east"));
            await(() -> Files.exists(controls.resolve("restarted-east")));
            await(() -> reconnects.count() > previousDisconnects && ready(EAST));
            assertThat(ready(WEST)).isTrue();
            assertThat(counted(WEST, Outcome.BROKER_RECONNECT)).isFalse();
            publish(east, EAST, false);
            assertThat(accepted.poll(DELIVERY_SECONDS, TimeUnit.SECONDS))
                .isNotNull()
                .extracting(IncomingTelemetryMessage::accountId)
                .isEqualTo(east.getAccountId());
            assertThat(retained.count()).isEqualTo(beforeRestart);
        } finally {
            long started = System.nanoTime();
            connections.stop();
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(SHUTDOWN_LIMIT);
        }
    }

    @Test
    void rejectsForeignTrustAndMissingClientCertificate() {
        var east = broker(EAST, System.getenv("VC_MQTT_EAST"));
        var west = broker(WEST, System.getenv("VC_MQTT_WEST"));
        west.setBrokerUrl(east.getBrokerUrl());
        assertThatThrownBy(() -> publish(west, EAST, false)).isInstanceOf(MqttException.class);
        east.setPrivateKey(null);
        east.setClientCertificate(null);
        assertThatThrownBy(() -> publish(east, EAST, false)).isInstanceOf(MqttException.class);
    }
}

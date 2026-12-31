package com.voltcanary.ingestion.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.voltcanary.ingestion.config.IngestionProperties;
import com.voltcanary.ingestion.ingress.IngressOrchestrator;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class MqttConnectionsTest {

    @Test
    void bindsNamedScopesAndFailsBeforeStartingOverlappingConsumers() {
        var properties = new MapConfigurationPropertySource(
            Map.of(
                "app.ingestion.mqtt.brokers.one.account-id",
                UUID.randomUUID().toString(),
                "app.ingestion.mqtt.brokers.one.source-ids",
                "meter,backup",
                "app.ingestion.mqtt.brokers.one.client-id",
                "one",
                "app.ingestion.mqtt.brokers.two.account-id",
                UUID.randomUUID().toString(),
                "app.ingestion.mqtt.brokers.two.source-ids",
                "meter",
                "app.ingestion.mqtt.brokers.two.client-id",
                "two"
            )
        );
        var config = new Binder(properties).bind("app.ingestion", IngestionProperties.class).get();
        assertThat(
            config.getMqtt().getBrokers().get("one").getSourceIds()
        ).containsExactlyInAnyOrder("meter", "backup");
        var metrics = new SimpleMeterRegistry();
        var connections = new MqttConnections(mock(IngressOrchestrator.class), metrics, config);
        assertThatThrownBy(connections::start).isInstanceOf(IllegalArgumentException.class);
        assertThat(metrics.getMeters()).isEmpty();
    }

    @Test
    void refusesTlsSecretsOnPlainTransportAndUnpairedKeys() {
        var settings = new IngestionProperties.MqttBroker();
        settings.setTrustList(java.nio.file.Path.of("ca.pem"));
        assertThatThrownBy(() -> MqttTls.validate(settings)).isInstanceOf(
            IllegalArgumentException.class
        );
        settings.setBrokerUrl("ssl://localhost:8883");
        settings.setPrivateKey(java.nio.file.Path.of("key.pem"));
        assertThatThrownBy(() -> MqttTls.validate(settings)).isInstanceOf(
            IllegalArgumentException.class
        );
    }
}

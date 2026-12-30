package com.voltcanary.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.when;

import com.voltcanary.ingestion.pipeline.IngestionResult;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.ingestion.adapter.http.HttpTelemetryAdapter;
import com.voltcanary.ingestion.adapter.mqtt.MqttPayloadMapper;
import com.voltcanary.ingestion.adapter.mqtt.MqttTelemetryAdapter;
import com.voltcanary.ingestion.adapter.mqtt.MqttTopicResolver;
import com.voltcanary.ingestion.adapter.registry.DefaultIngestionAdapterRegistry;
import com.voltcanary.ingestion.adapter.registry.RegistryBackedTelemetryIngressDispatcher;
import com.voltcanary.ingestion.config.IngestionProperties;
import com.voltcanary.ingestion.ingress.IngressOrchestrator;
import com.voltcanary.ingestion.mqtt.MqttIngress;
import com.voltcanary.ingestion.pipeline.TelemetryIngestionPipeline;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.junit.jupiter.api.Test;

class MqttIngressTest {

    @Test
    void routesSupportedMessageThroughAdapterAndPipeline() throws Exception {
        TelemetryIngestionPipeline pipeline = mock(TelemetryIngestionPipeline.class);
        when(pipeline.ingest(any())).thenReturn(
            new IngestionResult(IngestionResult.Outcome.ACCEPTED, java.util.UUID.randomUUID())
        );
        MqttIngress ingress = mqttIngress(pipeline);

        ingress.messageArrived(
            "voltcanary/sources/sim-fridge-001/telemetry",
            new MqttMessage(
                """
                {"timestamp":"2026-05-19T12:30:00Z","metrics":{"activePowerW":120.5}}
                """.getBytes()
            )
        );

        verify(pipeline).ingest(argThat(message -> "sim-fridge-001".equals(message.sourceId())));
    }

    @Test
    void rejectsUnsupportedTopicBeforePipeline() throws Exception {
        TelemetryIngestionPipeline pipeline = mock(TelemetryIngestionPipeline.class);
        MqttIngress ingress = mqttIngress(pipeline);

        ingress.messageArrived(
            "voltcanary/devices/sim-fridge-001/telemetry",
            new MqttMessage(
                """
                {"timestamp":"2026-05-19T12:30:00Z","metrics":{"activePowerW":120.5}}
                """.getBytes()
            )
        );

        verifyNoInteractions(pipeline);
    }

    @Test
    void rejectsInvalidPayloadBeforePipeline() throws Exception {
        TelemetryIngestionPipeline pipeline = mock(TelemetryIngestionPipeline.class);
        MqttIngress ingress = mqttIngress(pipeline);

        ingress.messageArrived(
            "voltcanary/sources/sim-fridge-001/telemetry",
            new MqttMessage("not-json".getBytes())
        );

        verifyNoInteractions(pipeline);
    }

    private static final String TOPIC = "voltcanary/sources/fixture/telemetry";
    private static final String COUNTER = "voltcanary.ingestion.mqtt.messages";
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

    private MqttMessage sample() {
        return new MqttMessage("""
            {"timestamp":"2026-05-19T12:30:00Z","metrics":{"activePowerW":120.5}}
            """.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    void reportsDuplicatesAndFilteredMessagesSeparately() {
        var pipeline = mock(TelemetryIngestionPipeline.class);
        when(pipeline.ingest(any()))
            .thenReturn(new IngestionResult(IngestionResult.Outcome.DUPLICATE, null))
            .thenReturn(new IngestionResult(IngestionResult.Outcome.FILTERED, null));
        var ingress = mqttIngress(pipeline);
        ingress.messageArrived(TOPIC, sample());
        ingress.messageArrived(TOPIC, sample());
        assertThat(meterRegistry.get(COUNTER).tag("outcome", "duplicate").counter().count()).isOne();
        assertThat(meterRegistry.get(COUNTER).tag("outcome", "filtered").counter().count()).isOne();
        assertThat(meterRegistry.find(COUNTER).tag("outcome", "accepted").counter()).isNull();
    }

    @Test
    void transientFailureEscapesCallbackWhileInvalidInputIsConsumed() {
        var pipeline = mock(TelemetryIngestionPipeline.class);
        var busy = new org.springframework.web.server.ResponseStatusException(
            org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE
        );
        when(pipeline.ingest(any())).thenThrow(busy).thenThrow(
            new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN)
        );
        var ingress = mqttIngress(pipeline);
        assertThatThrownBy(() -> ingress.messageArrived(TOPIC, sample())).isSameAs(busy);
        ingress.messageArrived(TOPIC, sample());
        assertThat(meterRegistry.get(COUNTER).tag("outcome", "retry").counter().count()).isOne();
        assertThat(meterRegistry.get(COUNTER).tag("outcome", "pipeline_rejection").counter().count()).isOne();
    }

    private MqttIngress mqttIngress(TelemetryIngestionPipeline pipeline) {
        IngestionProperties properties = new IngestionProperties();
        properties.getMqtt().setBrokerUrl("tcp://localhost:1883");
        properties.getMqtt().setClientId("test-client");
        properties.getMqtt().setTopicFilter("voltcanary/sources/+/telemetry");
        MqttTelemetryAdapter adapter = new MqttTelemetryAdapter(
            new MqttTopicResolver(),
            new MqttPayloadMapper(new ObjectMapper())
        );
        IngressOrchestrator orchestrator = new IngressOrchestrator(
            pipeline,
            new RegistryBackedTelemetryIngressDispatcher(
                new DefaultIngestionAdapterRegistry(List.of(new HttpTelemetryAdapter(), adapter))
            ),
            properties,
            meterRegistry
        );
        return new MqttIngress(orchestrator, meterRegistry, properties.getMqtt(), "fixture");
    }
}

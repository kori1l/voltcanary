package com.voltcanary.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.UsageDenied;
import com.voltcanary.ingestion.adapter.http.HttpTelemetryAdapter;
import com.voltcanary.ingestion.adapter.mqtt.MqttPayloadMapper;
import com.voltcanary.ingestion.adapter.mqtt.MqttTelemetryAdapter;
import com.voltcanary.ingestion.adapter.mqtt.MqttTopicResolver;
import com.voltcanary.ingestion.adapter.registry.DefaultIngestionAdapterRegistry;
import com.voltcanary.ingestion.adapter.registry.RegistryBackedTelemetryIngressDispatcher;
import com.voltcanary.ingestion.config.IngestionProperties;
import com.voltcanary.ingestion.failure.IngestionFailure;
import com.voltcanary.ingestion.ingress.IngressOrchestrator;
import com.voltcanary.ingestion.mqtt.MqttIngress;
import com.voltcanary.ingestion.pipeline.IngestionResult;
import com.voltcanary.ingestion.pipeline.TelemetryIngestionPipeline;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.junit.jupiter.api.Test;

class MqttIngressTest {

    @Test
    void routesSupportedMessageThroughAdapterAndPipeline() throws Exception {
        TelemetryIngestionPipeline pipeline = mock(TelemetryIngestionPipeline.class);
        when(pipeline.ingest(any())).thenReturn(
            new IngestionResult(IngestionResult.Outcome.ACCEPTED, UUID.randomUUID())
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
        return new MqttMessage(
            """
            {"timestamp":"2026-05-19T12:30:00Z","metrics":{"activePowerW":120.5}}
            """.getBytes(StandardCharsets.UTF_8)
        );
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
        assertThat(
            meterRegistry.get(COUNTER).tag("outcome", "duplicate").counter().count()
        ).isOne();
        assertThat(meterRegistry.get(COUNTER).tag("outcome", "filtered").counter().count()).isOne();
        assertThat(meterRegistry.find(COUNTER).tag("outcome", "accepted").counter()).isNull();
    }

    @Test
    void transientFailureEscapesCallbackWhileInvalidInputIsConsumed() {
        var pipeline = mock(TelemetryIngestionPipeline.class);
        var busy = new ApplicationFailure(
            IngestionFailure.DELIVERY_IN_PROGRESS,
            "Telemetry publication is in progress"
        );
        when(pipeline.ingest(any()))
            .thenThrow(busy)
            .thenThrow(
                new ApplicationFailure(
                    IngestionFailure.SOURCE_INACTIVE,
                    "Data source is not active"
                )
            );
        var ingress = mqttIngress(pipeline);
        assertThatThrownBy(() -> ingress.messageArrived(TOPIC, sample())).isSameAs(busy);
        ingress.messageArrived(TOPIC, sample());
        assertThat(meterRegistry.get(COUNTER).tag("outcome", "retry").counter().count()).isOne();
        assertThat(
            meterRegistry.get(COUNTER).tag("outcome", "pipeline_rejection").counter().count()
        ).isOne();
    }

    @Test
    void aRateLimitedReadingIsDeliveredAgainAndAnExhaustedAllowanceIsNot() {
        var pipeline = mock(TelemetryIngestionPipeline.class);
        var limited = new ApplicationFailure(
            IngestionFailure.RATE_LIMIT_EXCEEDED,
            "Ingestion rate limit exceeded"
        );
        var exhausted = new UsageDenied(
            new Commercial.Decision(
                Commercial.Reason.EXHAUSTED,
                Commercial.Recovery.CONTACT_OPERATOR,
                null,
                0,
                null
            )
        );
        when(pipeline.ingest(any())).thenThrow(limited).thenThrow(exhausted);
        var ingress = mqttIngress(pipeline);
        assertThatThrownBy(() -> ingress.messageArrived(TOPIC, sample())).isSameAs(limited);
        ingress.messageArrived(TOPIC, sample());
        assertThat(meterRegistry.get(COUNTER).tag("outcome", "retry").counter().count()).isOne();
        assertThat(
            meterRegistry.get(COUNTER).tag("outcome", "pipeline_rejection").counter().count()
        ).isOne();
    }

    private MqttIngress mqttIngress(TelemetryIngestionPipeline pipeline) {
        IngestionProperties properties = new IngestionProperties();
        properties.getMqtt().setBrokerUrl("tcp://127.0.0.1:1");
        properties.getMqtt().setClientId("test-client");
        properties.getMqtt().setTopicFilter("voltcanary/sources/+/telemetry");
        MqttTelemetryAdapter adapter = new MqttTelemetryAdapter(
            new MqttTopicResolver(),
            new MqttPayloadMapper(new ObjectMapper(), Clock.systemUTC())
        );
        IngressOrchestrator orchestrator = new IngressOrchestrator(
            pipeline,
            new RegistryBackedTelemetryIngressDispatcher(
                new DefaultIngestionAdapterRegistry(
                    List.of(new HttpTelemetryAdapter(Clock.systemUTC()), adapter)
                )
            ),
            properties,
            meterRegistry
        );
        return new MqttIngress(orchestrator, meterRegistry, properties.getMqtt(), "fixture");
    }
}

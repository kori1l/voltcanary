package com.voltcanary.ingestion.mqtt;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.web.UsageDenied;
import com.voltcanary.ingestion.adapter.mqtt.MqttAdapterRequest;
import com.voltcanary.ingestion.adapter.mqtt.MqttPayloadMappingException;
import com.voltcanary.ingestion.adapter.mqtt.MqttTopicResolver;
import com.voltcanary.ingestion.adapter.mqtt.UnsupportedMqttTopicException;
import com.voltcanary.ingestion.canonical.AdapterType;
import com.voltcanary.ingestion.canonical.ProtocolType;
import com.voltcanary.ingestion.canonical.TransportType;
import com.voltcanary.ingestion.config.IngestionProperties;
import com.voltcanary.ingestion.ingress.IngressOrchestrator;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallback;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

@Slf4j
public class MqttIngress implements MqttCallback {

    private static final String ADAPTER_ID = "generic-mqtt";

    /** The same reading can succeed later, so the broker must deliver it again. */
    private static final Set<FailureKind> RETRIED_KINDS = Set.copyOf(
        EnumSet.of(
            FailureKind.LIMIT_REACHED,
            FailureKind.INTERNAL,
            FailureKind.BAD_DEPENDENCY_RESPONSE,
            FailureKind.UNAVAILABLE
        )
    );

    private final IngressOrchestrator ingressOrchestrator;
    private final MeterRegistry meterRegistry;
    private static final int AT_LEAST_ONCE = 1;
    private static final long NO_DRAIN_MILLIS = 0;
    private static final long SHUTDOWN_DRAIN_MILLIS = 1000;
    private static final long DISCONNECT_TIMEOUT_MILLIS = 1000;
    private final IngestionProperties.MqttBroker settings;
    private final String broker;
    private final MqttTopicResolver topics = new MqttTopicResolver();
    private final ScheduledExecutorService sessions = Executors.newSingleThreadScheduledExecutor(
        Thread.ofPlatform().daemon().name("ingestion-mqtt-session").factory()
    );
    private MqttClient client;
    private volatile boolean subscribed;
    private boolean stopping;

    enum Outcome {
        ACCEPTED,
        FILTERED,
        DUPLICATE,
        UNSUPPORTED_TOPIC,
        INVALID_PAYLOAD,
        PIPELINE_REJECTION,
        RETRY,
        BROKER_RECONNECT,
        SUBSCRIPTION_FAILURE,
        RETAINED_IGNORED,
        OUT_OF_SCOPE,
    }

    public MqttIngress(
        IngressOrchestrator ingressOrchestrator,
        MeterRegistry meterRegistry,
        IngestionProperties.MqttBroker settings,
        String broker
    ) {
        this.ingressOrchestrator = ingressOrchestrator;
        this.meterRegistry = meterRegistry;
        this.settings = settings;
        this.broker = broker;
    }

    void start() throws Exception {
        if (present(settings.getUsername()) != present(settings.getPassword())) {
            throw new IllegalArgumentException("MQTT credentials must be supplied together");
        }
        if (
            settings.getConnectionTimeout().toSeconds() <= 0 ||
            settings.getReconnectInterval().toMillis() <= 0 ||
            settings.getClientId().isBlank()
        ) {
            throw new IllegalArgumentException("Invalid MQTT session settings");
        }
        MqttTls.validate(settings);
        client = new MqttClient(
            settings.getBrokerUrl(),
            settings.getClientId(),
            new MemoryPersistence()
        );
        client.setTimeToWait(settings.getConnectionTimeout().toMillis());
        client.setCallback(this);
        meterRegistry.gauge(
            "voltcanary.ingestion.mqtt.subscribed",
            Tags.of("broker", broker),
            this,
            ingress -> ingress.subscribed && ingress.client.isConnected() ? 1 : 0
        );
        sessions.scheduleWithFixedDelay(
            this::ensureSubscription,
            0,
            settings.getReconnectInterval().toMillis(),
            TimeUnit.MILLISECONDS
        );
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }

    private synchronized void ensureSubscription() {
        if (stopping || (subscribed && client.isConnected())) {
            return;
        }
        subscribed = false;
        try {
            if (!client.isConnected()) {
                MqttConnectOptions options = new MqttConnectOptions();
                options.setCleanSession(false);
                MqttTls.configure(settings, options);
                options.setConnectionTimeout(
                    Math.toIntExact(settings.getConnectionTimeout().toSeconds())
                );
                if (present(settings.getUsername())) {
                    options.setUserName(settings.getUsername());
                    options.setPassword(settings.getPassword().toCharArray());
                }
                client.connect(options);
            }
            var token = client.subscribeWithResponse(settings.getTopicFilter(), AT_LEAST_ONCE);
            int[] grants = token.getGrantedQos();
            if (grants == null || grants.length != 1 || grants[0] != AT_LEAST_ONCE) {
                throw new IllegalStateException("MQTT subscription QoS denied");
            }
            subscribed = client.isConnected();
        } catch (Exception failure) {
            if (client.isConnected()) {
                try {
                    client.disconnectForcibly(NO_DRAIN_MILLIS, DISCONNECT_TIMEOUT_MILLIS, false);
                } catch (Exception cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            record(Outcome.SUBSCRIPTION_FAILURE);
            log.warn(
                "MQTT subscription unavailable for {}, retry scheduled ({})",
                broker,
                failure.getClass().getSimpleName()
            );
        }
    }

    synchronized void stop() throws Exception {
        stopping = true;
        subscribed = false;
        sessions.shutdownNow();
        if (client != null) {
            try {
                if (client.isConnected()) {
                    client.disconnectForcibly(
                        SHUTDOWN_DRAIN_MILLIS,
                        DISCONNECT_TIMEOUT_MILLIS,
                        true
                    );
                }
            } finally {
                client.close(true);
            }
        }
    }

    @Override
    public void connectionLost(Throwable cause) {
        subscribed = false;
        record(Outcome.BROKER_RECONNECT);
    }

    @Override
    public void messageArrived(String topic, MqttMessage message) {
        if (message.isRetained()) {
            record(Outcome.RETAINED_IGNORED);
            return;
        }
        if (
            !settings.getSourceIds().isEmpty() &&
            topics.sourceId(topic).filter(settings.getSourceIds()::contains).isEmpty()
        ) {
            record(Outcome.OUT_OF_SCOPE);
            return;
        }
        try {
            var result = ingressOrchestrator.dispatch(
                AdapterType.GENERIC_MQTT,
                ProtocolType.MQTT,
                TransportType.MQTT,
                MqttAdapterRequest.class,
                new MqttAdapterRequest(topic, message.getPayload(), settings.getAccountId()),
                null
            );
            record(
                switch (result.outcome()) {
                    case ACCEPTED -> Outcome.ACCEPTED;
                    case FILTERED -> Outcome.FILTERED;
                    case DUPLICATE -> Outcome.DUPLICATE;
                }
            );
        } catch (UnsupportedMqttTopicException exception) {
            record(Outcome.UNSUPPORTED_TOPIC);
        } catch (MqttPayloadMappingException exception) {
            record(Outcome.INVALID_PAYLOAD);
        } catch (ApplicationFailure failure) {
            if (RETRIED_KINDS.contains(failure.kind())) {
                record(Outcome.RETRY);
                throw failure;
            }
            record(Outcome.PIPELINE_REJECTION);
        } catch (UsageDenied failure) {
            if (failure.getStatusCode().is5xxServerError()) {
                record(Outcome.RETRY);
                throw failure;
            }
            record(Outcome.PIPELINE_REJECTION);
        } catch (IllegalArgumentException failure) {
            record(Outcome.PIPELINE_REJECTION);
        } catch (RuntimeException failure) {
            // Paho closes the session without acknowledging this delivery.
            record(Outcome.RETRY);
            throw failure;
        }
    }

    @Override
    public void deliveryComplete(IMqttDeliveryToken token) {}

    private void record(Outcome outcome) {
        meterRegistry
            .counter(
                "voltcanary.ingestion.mqtt.messages",
                "adapter",
                ADAPTER_ID,
                "broker",
                broker,
                "outcome",
                outcome.name().toLowerCase(Locale.ROOT)
            )
            .increment();
    }
}

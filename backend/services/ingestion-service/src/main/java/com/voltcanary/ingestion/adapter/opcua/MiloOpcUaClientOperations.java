package com.voltcanary.ingestion.adapter.opcua;

import static org.eclipse.milo.opcua.stack.core.types.builtin.unsigned.Unsigned.uint;

import com.voltcanary.ingestion.adapter.api.AdapterFailure;
import com.voltcanary.ingestion.adapter.api.ConnectorAddressPolicy;
import com.voltcanary.ingestion.adapter.api.SourceRuntimeConfig;
import com.voltcanary.ingestion.adapter.http.CredentialProvider;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.milo.opcua.sdk.client.OpcUaClient;
import org.eclipse.milo.opcua.sdk.client.identity.IdentityProvider;
import org.eclipse.milo.opcua.sdk.client.subscriptions.OpcUaMonitoredItem;
import org.eclipse.milo.opcua.sdk.client.subscriptions.OpcUaSubscription;
import org.eclipse.milo.opcua.stack.core.types.builtin.DataValue;
import org.eclipse.milo.opcua.stack.core.types.builtin.DateTime;
import org.eclipse.milo.opcua.stack.core.types.builtin.StatusCode;
import org.eclipse.milo.opcua.stack.core.types.structured.EndpointDescription;
import org.springframework.stereotype.Component;

@Component
@Slf4j
class MiloOpcUaClientOperations implements OpcUaClientOperations {

    private static final long CLOSE_TIMEOUT_SECONDS = 5;
    private final CredentialProvider credentialProvider;
    private final ConnectorAddressPolicy addresses;

    MiloOpcUaClientOperations(
        CredentialProvider credentialProvider,
        ConnectorAddressPolicy addresses
    ) {
        this.credentialProvider = credentialProvider;
        this.addresses = addresses;
    }

    @Override
    public OpcUaAdapterConfig configuration(SourceRuntimeConfig source) {
        return OpcUaAdapterConfig.from(source, credentialProvider);
    }

    @Override
    public OpcUaSubscriptionHandle subscribe(
        OpcUaAdapterConfig config,
        OpcUaValueChangeHandler handler
    ) {
        OpcUaClient client = null;
        try {
            IdentityProvider identityProvider = new OpcUaSecurity(
                config,
                credentialProvider
            ).identity();
            client = createClient(config, identityProvider);
            long timeoutMillis = config.sessionTimeout().toMillis();
            client.connectAsync().get(timeoutMillis, TimeUnit.MILLISECONDS);
            var subscription = new OpcUaSubscription(
                client,
                config.publishingInterval().toMillis()
            );
            var gate = new SubscriptionGate(config, handler);
            subscription.setSubscriptionListener(gate);
            subscription
                .createAsync()
                .toCompletableFuture()
                .get(timeoutMillis, TimeUnit.MILLISECONDS);
            for (OpcUaNodeMapping mapping : config.nodes()) {
                var item = OpcUaMonitoredItem.newDataItem(
                    OpcUaNodeResolver.resolve(client, mapping)
                );
                item.setSamplingInterval(config.samplingInterval().toMillis());
                item.setQueueSize(uint(config.queueSize()));
                item.setDiscardOldest(true);
                item.setDataValueListener((ignored, value) -> gate.receive(mapping, value));
                subscription.addMonitoredItem(item);
            }
            var results = subscription.createMonitoredItems();
            if (
                results.size() != config.nodes().size() ||
                results.stream().anyMatch(result -> !result.isGood())
            ) {
                throw new AdapterFailure(AdapterFailure.Code.ENDPOINT_REJECTED, null);
            }
            gate.activate();
            return new MiloOpcUaSubscriptionHandle(client, subscription, gate);
        } catch (Exception exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            if (client != null) {
                try {
                    client.disconnectAsync().get(CLOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                } catch (Exception cleanup) {
                    if (cleanup instanceof InterruptedException) {
                        Thread.currentThread().interrupt();
                    }
                    exception.addSuppressed(cleanup);
                }
            }
            if (exception instanceof AdapterFailure failure) {
                throw failure;
            }
            if (exception instanceof RuntimeException failure) {
                throw new AdapterFailure(AdapterFailure.classify(failure), failure);
            }
            throw new AdapterFailure(AdapterFailure.Code.OPERATION_FAILED, exception);
        }
    }

    OpcUaClient createClient(
        OpcUaAdapterConfig config,
        IdentityProvider identity
    ) throws Exception {
        var secure = new OpcUaSecurity(config, credentialProvider).prepare();
        addresses.require(config.endpoint().getHost());
        return OpcUaClient.create(
            config.endpoint().toString(),
            endpoints -> selectEndpoint(config, endpoints),
            transport -> {},
            builder ->
                secure
                    .apply(builder)
                    .setIdentityProvider(identity)
                    .setSessionTimeout(uint(config.sessionTimeout().toMillis()))
                    .setRequestTimeout(uint(config.sessionTimeout().toMillis()))
        );
    }

    static Optional<EndpointDescription> selectEndpoint(
        OpcUaAdapterConfig config,
        List<EndpointDescription> endpoints
    ) {
        return endpoints
            .stream()
            .filter(endpoint -> matchesSecurityPolicy(config, endpoint))
            .findFirst();
    }

    private static boolean matchesSecurityPolicy(
        OpcUaAdapterConfig config,
        EndpointDescription endpoint
    ) {
        return (
            config.securityPolicy().getUri().equals(endpoint.getSecurityPolicyUri()) &&
            config.securityMode() == endpoint.getSecurityMode() &&
            endpoint.getEndpointUrl() != null &&
            config.endpoint().equals(URI.create(endpoint.getEndpointUrl()))
        );
    }

    // Servers can send initial values before all monitored item results arrive.
    static final class SubscriptionGate implements OpcUaSubscription.SubscriptionListener {

        private final OpcUaValueChangeHandler handler;
        private final Deque<Runnable> pending = new ArrayDeque<>();
        private final int capacity;
        private boolean active;
        private boolean closed;

        SubscriptionGate(OpcUaAdapterConfig config, OpcUaValueChangeHandler handler) {
            this.handler = handler;
            capacity = Math.multiplyExact(config.nodes().size(), config.queueSize());
        }

        void receive(OpcUaNodeMapping mapping, DataValue value) {
            synchronized (this) {
                if (closed) {
                    return;
                }
                if (!active) {
                    if (pending.size() < capacity) {
                        pending.add(() -> handleValue(mapping, value, handler));
                    } else {
                        close();
                    }
                    return;
                }
            }
            handleValue(mapping, value, handler);
        }

        void activate() {
            while (true) {
                Runnable delivery;
                synchronized (this) {
                    if (closed) {
                        throw new IllegalStateException("OPC UA setup interrupted or queue full");
                    }
                    if (pending.isEmpty()) {
                        active = true;
                        return;
                    }
                    delivery = pending.removeFirst();
                }
                delivery.run();
            }
        }

        synchronized void close() {
            closed = true;
            pending.clear();
        }

        private void failed() {
            synchronized (this) {
                if (closed) {
                    return;
                }
                close();
                if (!active) {
                    return;
                }
            }
            handler.onFailure(new AdapterFailure(AdapterFailure.Code.SUBSCRIPTION_LOST, null));
        }

        @Override
        public void onTransferFailed(OpcUaSubscription subscription, StatusCode status) {
            failed();
        }

        @Override
        public void onWatchdogTimerElapsed(OpcUaSubscription subscription) {
            failed();
        }

        @Override
        public void onStatusChanged(OpcUaSubscription subscription, StatusCode status) {
            if (!status.isGood()) {
                failed();
            }
        }
    }

    static void handleValue(
        OpcUaNodeMapping mapping,
        DataValue value,
        OpcUaValueChangeHandler handler
    ) {
        if (value.getStatusCode() == null || !value.getStatusCode().isGood()) {
            handler.onFailure(
                new IllegalStateException(
                    "OPC UA node status is not good for metric " + mapping.metric()
                )
            );
            return;
        }
        handler.onValue(
            new OpcUaNodeValue(
                mapping,
                value.getValue(),
                instant(value.getSourceTime()),
                instant(value.getServerTime())
            )
        );
    }

    private static Instant instant(DateTime dateTime) {
        return dateTime == null || dateTime.isNull() ? null : dateTime.getJavaInstant();
    }

    private record MiloOpcUaSubscriptionHandle(
        OpcUaClient client,
        OpcUaSubscription subscription,
        SubscriptionGate gate
    ) implements OpcUaSubscriptionHandle {
        @Override
        public void close() {
            gate.close();
            try {
                subscription
                    .deleteAsync()
                    .toCompletableFuture()
                    .get(CLOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (Exception failure) {
                // Disconnect below still closes the local socket even if deleteSubscription fails.
                closeFailed("subscription", failure);
            }
            try {
                client.disconnectAsync().get(CLOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (Exception failure) {
                // Best-effort close during lease loss and config replacement.
                closeFailed("client", failure);
            }
        }

        private static void closeFailed(String part, Exception failure) {
            if (failure instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn(
                "opcUaCloseFailed part={} reason={}",
                part,
                failure.getClass().getSimpleName()
            );
        }
    }
}

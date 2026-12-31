package com.voltcanary.ingestion.adapter.opcua;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.ingestion.adapter.api.SourceRuntimeConfig;
import com.voltcanary.ingestion.canonical.AdapterType;
import com.voltcanary.ingestion.canonical.ProtocolType;
import com.voltcanary.ingestion.canonical.TransportType;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.eclipse.milo.opcua.sdk.client.OpcUaClient;
import org.eclipse.milo.opcua.sdk.client.identity.IdentityProvider;
import org.eclipse.milo.opcua.stack.core.types.builtin.DataValue;
import org.eclipse.milo.opcua.stack.core.types.builtin.StatusCode;
import org.eclipse.milo.opcua.stack.core.types.structured.EndpointDescription;
import org.junit.jupiter.api.Test;

class MiloEndpointPolicyTest {

    @Test
    void uncertainSamplesCannotReachTheTelemetryPipeline() {
        var handler = mock(OpcUaValueChangeHandler.class);
        var value = new DataValue(StatusCode.UNCERTAIN);
        MiloOpcUaClientOperations.handleValue(config().nodes().getFirst(), value, handler);
        verify(handler).onFailure(org.mockito.ArgumentMatchers.any(IllegalStateException.class));
        org.mockito.Mockito.verifyNoMoreInteractions(handler);
    }

    @Test
    void holdsInitialCallbacksAndFencesRetiredSubscriptions() {
        var config = config();
        var handler = mock(OpcUaValueChangeHandler.class);
        var gate = new MiloOpcUaClientOperations.SubscriptionGate(config, handler);
        var node = config.nodes().getFirst();
        gate.receive(node, new DataValue(StatusCode.GOOD));
        org.mockito.Mockito.verifyNoInteractions(handler);
        gate.activate();
        verify(handler).onValue(org.mockito.ArgumentMatchers.any(OpcUaNodeValue.class));
        gate.onTransferFailed(null, StatusCode.BAD);
        gate.onWatchdogTimerElapsed(null);
        gate.receive(node, new DataValue(StatusCode.GOOD));
        verify(handler).onFailure(org.mockito.ArgumentMatchers.any(IllegalStateException.class));
        org.mockito.Mockito.verifyNoMoreInteractions(handler);
    }

    @Test
    void refusesStartupWhenInitialNotificationQueueOverflows() {
        var config = config();
        var handler = mock(OpcUaValueChangeHandler.class);
        var gate = new MiloOpcUaClientOperations.SubscriptionGate(config, handler);
        for (int index = 0; index <= config.queueSize(); index++) {
            gate.receive(config.nodes().getFirst(), new DataValue(StatusCode.GOOD));
        }
        assertThatThrownBy(gate::activate).isInstanceOf(IllegalStateException.class);
        org.mockito.Mockito.verifyNoInteractions(handler);
    }

    private OpcUaAdapterConfig config() {
        return OpcUaAdapterConfig.from(
            new SourceRuntimeConfig(
                "source",
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                AdapterType.GENERIC_OPC_UA,
                ProtocolType.OPC_UA,
                TransportType.TCP,
                SourceStatus.ACTIVE,
                "v1",
                "v1",
                Map.of("nodes", List.of(Map.of("metric", "power", "nodeId", "ns=2;s=Power"))),
                Map.of(
                    "endpointUrl",
                    "opc.tcp://sensor.example:4840",
                    "securityPolicy",
                    "Basic256Sha256"
                ),
                Map.of(
                    "applicationCertificate",
                    "app",
                    "applicationPrivateKey",
                    "key",
                    "trustList",
                    "server"
                ),
                "default",
                1
            )
        );
    }

    @Test
    void deniesMissingApplicationGrantBeforeDiscovery() {
        var operations = new MiloOpcUaClientOperations(
            (reference, access) -> java.util.Optional.empty(),
            host -> {}
        );
        assertThatThrownBy(() -> operations.subscribe(config(), null)).isInstanceOfSatisfying(
            com.voltcanary.ingestion.adapter.api.AdapterFailure.class,
            failure ->
                assertThat(
                    com.voltcanary.ingestion.adapter.api.AdapterFailure.classify(failure)
                ).isEqualTo(com.voltcanary.ingestion.adapter.api.AdapterFailure.Code.ACCESS_DENIED)
        );
    }

    @Test
    void disconnectsClientWhenSessionCreationFails() {
        var client = mock(OpcUaClient.class, RETURNS_DEEP_STUBS);
        when(client.disconnectAsync()).thenReturn(CompletableFuture.completedFuture(client));
        when(client.connectAsync()).thenReturn(
            CompletableFuture.failedFuture(new IllegalStateException("Session rejected"))
        );
        var operations = new MiloOpcUaClientOperations(
            (reference, access) -> java.util.Optional.empty(),
            host -> {}
        ) {
            @Override
            OpcUaClient createClient(OpcUaAdapterConfig config, IdentityProvider identity) {
                return client;
            }
        };
        assertThatThrownBy(() -> operations.subscribe(config(), null)).isInstanceOf(
            IllegalStateException.class
        );
        verify(client).disconnectAsync();
    }

    @Test
    void neverDowngradesAnExplicitPolicyToTheFirstAvailableEndpoint() {
        var source = new SourceRuntimeConfig(
            "source",
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            AdapterType.GENERIC_OPC_UA,
            ProtocolType.OPC_UA,
            TransportType.TCP,
            SourceStatus.ACTIVE,
            "v1",
            "v1",
            Map.of("nodes", List.of(Map.of("metric", "power", "nodeId", "ns=2;s=Power"))),
            Map.of(
                "endpointUrl",
                "opc.tcp://sensor.example:4840",
                "securityPolicy",
                "Basic256Sha256"
            ),
            Map.of(
                "applicationCertificate",
                "app",
                "applicationPrivateKey",
                "key",
                "trustList",
                "server"
            ),
            "default",
            1
        );
        var config = OpcUaAdapterConfig.from(source);
        var insecure = mock(EndpointDescription.class);
        when(insecure.getSecurityPolicyUri()).thenReturn(
            "http://opcfoundation.org/UA/SecurityPolicy#None"
        );
        var required = mock(EndpointDescription.class);
        when(required.getEndpointUrl()).thenReturn(config.endpoint().toString());
        when(required.getSecurityMode()).thenReturn(
            org.eclipse.milo.opcua.stack.core.types.enumerated.MessageSecurityMode.Sign
        );
        when(required.getSecurityPolicyUri()).thenReturn(
            "http://opcfoundation.org/UA/SecurityPolicy#Basic256Sha256"
        );
        assertThat(MiloOpcUaClientOperations.selectEndpoint(config, List.of(insecure))).isEmpty();
        assertThat(MiloOpcUaClientOperations.selectEndpoint(config, List.of(required))).isEmpty();
        when(required.getSecurityMode()).thenReturn(config.securityMode());
        assertThat(
            MiloOpcUaClientOperations.selectEndpoint(config, List.of(insecure, required))
        ).contains(required);
        assertThat(MiloOpcUaClientOperations.selectEndpoint(config, List.of())).isEmpty();
    }
}

package com.voltcanary.ingestion.adapter.opcua;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.ingestion.adapter.api.SourceRuntimeConfig;
import com.voltcanary.ingestion.adapter.http.CredentialProvider;
import com.voltcanary.ingestion.canonical.AdapterType;
import com.voltcanary.ingestion.canonical.ProtocolType;
import com.voltcanary.ingestion.canonical.TransportType;
import java.net.URI;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.eclipse.milo.opcua.stack.core.security.SecurityPolicy;
import org.eclipse.milo.opcua.stack.core.types.enumerated.MessageSecurityMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class OpcUaAdapterConfigTest {

    private static final String ENDPOINT = "opc.tcp://plc.example:4840";
    private static final Map<String, String> APPLICATION = Map.of(
        "trustList",
        "trust",
        "applicationCertificate",
        "certificate",
        "applicationPrivateKey",
        "key"
    );

    @Test
    void anEndpointAloneGivesAnAnonymousUnsecuredSessionWithTheDefaults() {
        var config = OpcUaAdapterConfig.from(source(Map.of("endpointUrl", ENDPOINT), Map.of()));

        assertThat(config.endpoint()).isEqualTo(URI.create(ENDPOINT));
        assertThat(config.credentialAccess().endpoint()).isEqualTo(URI.create(ENDPOINT));
        assertThat(config.securityPolicy()).isEqualTo(SecurityPolicy.None);
        assertThat(config.securityMode()).isEqualTo(MessageSecurityMode.None);
        assertThat(config.samplingInterval()).isEqualTo(config.publishingInterval());
    }

    @Test
    void aSecuredSessionSignsAndEncryptsByDefault() {
        var config = OpcUaAdapterConfig.from(
            source(
                Map.of(
                    "endpointUrl",
                    ENDPOINT,
                    "securityPolicy",
                    "Basic256Sha256",
                    "publishingInterval",
                    "250ms"
                ),
                APPLICATION
            )
        );

        assertThat(config.securityMode()).isEqualTo(MessageSecurityMode.SignAndEncrypt);
        assertThat(config.trustListRef()).isEqualTo("trust");
        assertThat(config.samplingInterval()).isEqualTo(Duration.ofMillis(250));
    }

    @Test
    void anEndpointReferenceNeedsAGrantForTheSource() {
        var source = source(Map.of("endpointReference", "plant"), Map.of());

        assertThat(
            OpcUaAdapterConfig.from(source, endpoints(URI.create(ENDPOINT))).endpoint()
        ).isEqualTo(URI.create(ENDPOINT));
        assertThatThrownBy(() -> OpcUaAdapterConfig.from(source, endpoints(null))).isInstanceOf(
            SecurityException.class
        );
        assertThatThrownBy(() -> OpcUaAdapterConfig.from(source)).isInstanceOf(
            SecurityException.class
        );
    }

    @ParameterizedTest
    @MethodSource("refusedConfigurations")
    void anUnsafeOrIncompleteConfigurationIsRefused(
        Map<String, Object> changes,
        Map<String, String> references,
        String message
    ) {
        var config = new HashMap<String, Object>(Map.of("endpointUrl", ENDPOINT));
        config.putAll(changes);

        assertThatThrownBy(() -> OpcUaAdapterConfig.from(source(config, references)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining(message);
    }

    static Stream<Arguments> refusedConfigurations() {
        String policy = "securityPolicy";
        String mode = "securityMode";
        String secured = "Basic256Sha256";
        return Stream.of(
            Arguments.of(Map.of("endpointUrl", " "), Map.of(), "endpointUrl"),
            Arguments.of(Map.of("endpointUrl", "http://plc.example"), Map.of(), "endpointUrl"),
            Arguments.of(
                Map.of("endpointUrl", "opc.tcp://a:b@plc.example"),
                Map.of(),
                "endpointUrl"
            ),
            Arguments.of(Map.of("endpointReference", "plant"), Map.of(), "endpointReference"),
            Arguments.of(Map.of(policy, "Basic256"), APPLICATION, "Basic256"),
            Arguments.of(Map.of(policy, secured, mode, "None"), APPLICATION, mode),
            Arguments.of(Map.of(mode, "Sign"), Map.of(), mode),
            Arguments.of(
                Map.of("authenticationMode", "USERNAME"),
                Map.of("username", "u", "password", "p"),
                mode
            ),
            Arguments.of(Map.of("authenticationMode", "USERNAME"), Map.of(), mode),
            Arguments.of(Map.of(policy, secured), Map.of(), "credentialReferences"),
            Arguments.of(Map.of(), APPLICATION, "credentialReferences"),
            Arguments.of(Map.of("sessionTimeout", 0), Map.of(), "sessionTimeout"),
            Arguments.of(Map.of("publishingInterval", 0), Map.of(), "publishingInterval"),
            Arguments.of(Map.of("samplingInterval", 0), Map.of(), "samplingInterval"),
            Arguments.of(Map.of("queueSize", 0), Map.of(), "queueSize")
        );
    }

    private static CredentialProvider endpoints(URI endpoint) {
        return new CredentialProvider() {
            @Override
            public Optional<String> resolve(String credentialReference, Access access) {
                return Optional.empty();
            }

            @Override
            public Optional<URI> endpoint(String reference, UUID accountId, UUID sourceId) {
                return Optional.ofNullable(endpoint);
            }
        };
    }

    private static SourceRuntimeConfig source(
        Map<String, Object> adapterConfig,
        Map<String, String> references
    ) {
        return new SourceRuntimeConfig(
            "source-1",
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            AdapterType.GENERIC_OPC_UA,
            ProtocolType.OPC_UA,
            TransportType.TCP,
            SourceStatus.ACTIVE,
            "v1",
            "v1",
            Map.of("nodes", List.of(Map.of("metric", "powerW", "nodeId", "ns=2;s=Power"))),
            adapterConfig,
            references,
            "default",
            1L
        );
    }
}

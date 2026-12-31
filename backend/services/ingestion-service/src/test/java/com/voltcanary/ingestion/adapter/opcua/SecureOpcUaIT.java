package com.voltcanary.ingestion.adapter.opcua;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voltcanary.common.business.source.OpcUaAuthenticationMode;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.ingestion.adapter.api.SourceRuntimeConfig;
import com.voltcanary.ingestion.adapter.http.ConnectorCredentialGrants;
import com.voltcanary.ingestion.adapter.http.CredentialProvider;
import com.voltcanary.ingestion.canonical.AdapterType;
import com.voltcanary.ingestion.canonical.ProtocolType;
import com.voltcanary.ingestion.canonical.TransportType;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.eclipse.milo.opcua.stack.core.types.enumerated.MessageSecurityMode;
import org.junit.jupiter.api.Test;

/** Run with scripts/connectivity/secure_opc.py. */
class SecureOpcUaIT {

    private static final int WAIT_SECONDS = 15;
    private static final URI ENDPOINT = URI.create(System.getenv("VC_OPC_URL"));
    private final UUID account = UUID.randomUUID();
    private final UUID source = UUID.randomUUID();
    private final Map<String, String> secrets = new HashMap<>();
    private final ConnectorCredentialGrants grants = new ConnectorCredentialGrants();
    private final MiloOpcUaClientOperations operations = new MiloOpcUaClientOperations(
        new CredentialProvider() {
            @Override
            public Optional<String> resolve(String reference, Access access) {
                assertThat(access).isEqualTo(new Access(account, source, ENDPOINT));
                return Optional.ofNullable(secrets.get(reference));
            }

            @Override
            public Optional<URI> endpoint(String reference, UUID owner, UUID id) {
                return new com.voltcanary.ingestion.adapter.http.EnvironmentCredentialProvider(
                    grants
                ).endpoint(reference, owner, id);
            }
        },
        host -> {}
    );

    SecureOpcUaIT() throws Exception {
        grants.setEndpoints(
            List.of(new ConnectorCredentialGrants.EndpointGrant(account, source, "meter", ENDPOINT))
        );
        for (var name : List.of(
            "server",
            "application",
            "application.key",
            "user",
            "user.key",
            "replacement",
            "replacement.key",
            "expired"
        )) {
            secrets.put(
                name,
                Files.readString(Path.of(System.getenv("VC_OPC_DIR"), name + ".pem"))
            );
        }
        secrets.put("login", "meter");
        secrets.put("password", System.getenv("VC_OPC_PASSWORD"));
    }

    private SourceRuntimeConfig source(OpcUaAuthenticationMode auth, MessageSecurityMode mode) {
        var refs = new HashMap<>(
            Map.of(
                "applicationCertificate",
                "application",
                "applicationPrivateKey",
                "application.key",
                "trustList",
                "server"
            )
        );
        if (auth == OpcUaAuthenticationMode.USERNAME) {
            refs.put("username", "login");
            refs.put("password", "password");
        } else {
            refs.put("clientCertificate", "user");
            refs.put("privateKey", "user.key");
        }
        return new SourceRuntimeConfig(
            "meter",
            source,
            account,
            UUID.randomUUID(),
            AdapterType.GENERIC_OPC_UA,
            ProtocolType.OPC_UA,
            TransportType.TCP,
            SourceStatus.ACTIVE,
            "v1",
            "v1",
            Map.of(
                "nodes",
                List.of(
                    Map.of("metric", "power", "browsePath", "Power", "namespaceUri", "urn:vc:meter")
                )
            ),
            Map.of(
                "endpointReference",
                "meter",
                "securityPolicy",
                "Basic256Sha256",
                "securityMode",
                mode.name(),
                "authenticationMode",
                auth.name(),
                "publishingInterval",
                "250ms",
                "sessionTimeout",
                "5s"
            ),
            refs,
            "default",
            1L
        );
    }

    private void read(SourceRuntimeConfig source) throws Exception {
        var observation = new CompletableFuture<OpcUaNodeValue>();
        var handler = new OpcUaValueChangeHandler() {
            public void onValue(OpcUaNodeValue value) {
                observation.complete(value);
            }

            public void onFailure(RuntimeException error) {
                observation.completeExceptionally(error);
            }
        };
        try (var ignored = operations.subscribe(operations.configuration(source), handler)) {
            var value = observation.get(WAIT_SECONDS, TimeUnit.SECONDS);
            assertThat(new OpcUaValueMapper().map(value.mapping(), value.value())).isEqualTo(301.0);
        }
    }

    @Test
    void authenticatesBothIdentitiesAndReloadsRotatedUser() throws Exception {
        read(source(OpcUaAuthenticationMode.USERNAME, MessageSecurityMode.SignAndEncrypt));
        var config = source(
            OpcUaAuthenticationMode.CERTIFICATE,
            MessageSecurityMode.SignAndEncrypt
        );
        read(config);
        secrets.put("user", secrets.get("replacement"));
        secrets.put("user.key", secrets.get("replacement.key"));
        read(config);
        read(source(OpcUaAuthenticationMode.CERTIFICATE, MessageSecurityMode.Sign));
    }

    @Test
    void rejectsUnregisteredApplicationEvenWithAuthorizedUser() {
        secrets.put("application", secrets.get("replacement"));
        secrets.put("application.key", secrets.get("replacement.key"));
        assertThatThrownBy(() ->
            read(source(OpcUaAuthenticationMode.CERTIFICATE, MessageSecurityMode.SignAndEncrypt))
        ).hasStackTraceContaining("Bad_CertificateUntrusted");
    }

    @Test
    void refusesWrongPasswordAndUnregisteredCertificate() {
        secrets.put("password", "wrong");
        assertThatThrownBy(() ->
            read(source(OpcUaAuthenticationMode.USERNAME, MessageSecurityMode.SignAndEncrypt))
        ).hasStackTraceContaining("Bad_UserAccessDenied");
        secrets.put("user", secrets.get("application"));
        secrets.put("user.key", secrets.get("application.key"));
        assertThatThrownBy(() ->
            read(source(OpcUaAuthenticationMode.CERTIFICATE, MessageSecurityMode.SignAndEncrypt))
        ).hasStackTraceContaining("Bad_UserAccessDenied");
    }

    @Test
    void rejectsWrongAccountExpiredCertificateWrongKeyAndUnknownServer() {
        var config = source(
            OpcUaAuthenticationMode.CERTIFICATE,
            MessageSecurityMode.SignAndEncrypt
        );
        String original = secrets.put("user", secrets.get("expired"));
        assertThatThrownBy(() -> read(config)).isInstanceOf(IllegalStateException.class);
        secrets.put("user", secrets.get("replacement"));
        assertThatThrownBy(() -> read(config)).isInstanceOf(IllegalStateException.class);
        secrets.put("user", original);
        secrets.put("server", original);
        assertThatThrownBy(() -> read(config)).hasStackTraceContaining("Bad_CertificateUntrusted");
        grants.setEndpoints(
            List.of(
                new ConnectorCredentialGrants.EndpointGrant(
                    UUID.randomUUID(),
                    source,
                    "meter",
                    ENDPOINT
                )
            )
        );
        assertThatThrownBy(() -> read(config)).isInstanceOf(SecurityException.class);
    }
}

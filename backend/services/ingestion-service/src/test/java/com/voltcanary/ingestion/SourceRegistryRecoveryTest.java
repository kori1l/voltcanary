package com.voltcanary.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.device.SourceRuntimeConfigEvent;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.canonical.IngestionContext;
import com.voltcanary.ingestion.canonical.TelemetryOrigin;
import com.voltcanary.ingestion.source.InternalDataSourceResponse;
import com.voltcanary.ingestion.source.SourceRegistryCache;
import com.voltcanary.ingestion.source.SourceRegistryLookup;
import com.voltcanary.ingestion.source.SourceResolver;
import com.voltcanary.ingestion.source.SourceTokenValidator;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class SourceRegistryRecoveryTest {

    private final UUID id = UUID.randomUUID();
    private final UUID account = UUID.randomUUID();
    private final UUID device = UUID.randomUUID();
    private final SourceRegistryCache cache = new SourceRegistryCache();
    private final SourceRegistryLookup registry = mock(SourceRegistryLookup.class);
    private final SourceResolver resolver = new SourceResolver(
        cache,
        new SourceTokenValidator(),
        registry
    );

    @Test
    void recoveredCredentialSurvivesDelayedCreateButAcceptsLaterRevocation() throws Exception {
        var snapshot = snapshot("current-token", "ACTIVE", 20L);
        when(registry.tokenPrefix(snapshot.tokenPrefix())).thenReturn(Optional.of(snapshot));
        assertThat(resolver.resolve(message("current-token")).dataSourceId()).isEqualTo(id);
        cache.apply(event(snapshot("old-token", "ACTIVE", 10L)));
        assertThat(resolver.resolve(message("current-token")).dataSourceId()).isEqualTo(id);
        assertThat(cache.getByTokenPrefix("old-token")).isEmpty();
        cache.apply(event(snapshot("current-token", "REVOKED", 30L)));
        assertThatThrownBy(() -> resolver.resolve(message("current-token"))).isInstanceOfSatisfying(
            ApplicationFailure.class,
            failure -> assertThat(failure.kind()).isEqualTo(FailureKind.FORBIDDEN)
        );
    }

    @Test
    void justRotatedOwnerCredentialReplacesOlderPopulatedCache() throws Exception {
        var old = snapshot("old-token", "ACTIVE", 10L);
        var current = snapshot("new-token", "ACTIVE", 20L);
        cache.apply(event(old));
        when(registry.tokenPrefix(current.tokenPrefix())).thenReturn(Optional.of(current));
        assertThat(resolver.resolve(message("new-token")).dataSourceId()).isEqualTo(id);
        assertThat(cache.getByTokenPrefix("old-token")).isEmpty();
        cache.apply(event(old));
        assertThat(resolver.resolve(message("new-token")).dataSourceId()).isEqualTo(id);
    }

    @Test
    void ownerHttpSnapshotMustSupplyPositiveRevisionAndNamedStatus() throws Exception {
        var mapper = new ObjectMapper();
        var response = new AtomicReference<Object>(snapshot("current-token", "ACTIVE", 0L));
        var authorization = new AtomicReference<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/data-sources/by-token-prefix/", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("X-Internal-Service-Token"));
            byte[] body = mapper.writeValueAsBytes(response.get());
            exchange.sendResponseHeaders(200, body.length);
            try (var stream = exchange.getResponseBody()) {
                stream.write(body);
            }
        });
        server.start();
        try {
            var lookup = new SourceRegistryLookup(
                mapper,
                "http://127.0.0.1:" + server.getAddress().getPort(),
                "internal-fixture"
            );
            assertThatThrownBy(() -> lookup.tokenPrefix("current-token")).isInstanceOfSatisfying(
                ApplicationFailure.class,
                failure -> assertThat(failure.kind()).isEqualTo(FailureKind.UNAVAILABLE)
            );
            response.set(snapshot("current-token", "ACTIVE", 20L));
            assertThat(lookup.tokenPrefix("current-token")).hasValueSatisfying(value ->
                assertThat(value.configVersion()).isEqualTo(20L)
            );
            assertThat(authorization.get()).isEqualTo("internal-fixture");
            for (String invalid : java.util.List.of(
                "0",
                "1",
                "true",
                "1.0",
                "\"0\"",
                "\"UNSUPPORTED\""
            )) {
                var malformed = mapper.<com.fasterxml.jackson.databind.node.ObjectNode>valueToTree(
                    snapshot("current-token", "ACTIVE", 20L)
                );
                malformed.set("status", mapper.readTree(invalid));
                response.set(malformed);
                assertThatThrownBy(() ->
                    lookup.tokenPrefix("current-token")
                ).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
                    assertThat(failure.kind()).isEqualTo(FailureKind.UNAVAILABLE)
                );
            }
        } finally {
            server.stop(0);
        }
    }

    private InternalDataSourceResponse snapshot(
        String token,
        String status,
        long version
    ) throws Exception {
        var hash = HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8))
        );
        return new InternalDataSourceResponse(
            account,
            device,
            id,
            "revision-test",
            "SIMULATOR",
            "REST",
            SourceStatus.parse(status),
            token,
            hash,
            Map.of(),
            version
        );
    }

    private SourceRuntimeConfigEvent event(InternalDataSourceResponse source) {
        return new SourceRuntimeConfigEvent(
            UUID.randomUUID(),
            "v1",
            source.externalId(),
            id,
            account,
            device,
            "GENERIC_HTTP_PUSH",
            "REST",
            "HTTP",
            source.status().name(),
            "v1",
            "v1",
            Map.of(),
            Map.of(),
            Map.of(),
            source.tokenPrefix(),
            source.tokenHash(),
            "local",
            source.configVersion(),
            Instant.now(),
            null,
            "device-service"
        );
    }

    private IncomingTelemetryMessage message(String token) {
        return new IncomingTelemetryMessage(
            "revision-test",
            device,
            account,
            Instant.now(),
            Instant.now(),
            Map.of("activePowerW", 100),
            TelemetryOrigin.httpPush(),
            new IngestionContext(null, token, null, Map.of()),
            false
        );
    }
}

package com.voltcanary.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.canonical.IngestionContext;
import com.voltcanary.ingestion.canonical.TelemetryOrigin;
import com.voltcanary.ingestion.failure.IngestionFailure;
import com.voltcanary.ingestion.source.InternalDataSourceResponse;
import com.voltcanary.ingestion.source.SourceRegistryCache;
import com.voltcanary.ingestion.source.SourceRegistryLookup;
import com.voltcanary.ingestion.source.SourceResolver;
import com.voltcanary.ingestion.source.SourceTokenValidator;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SourceResolverTest {

    private final SourceRegistryCache cache = new SourceRegistryCache();
    private final SourceResolver resolver = new SourceResolver(
        cache,
        new SourceTokenValidator(),
        org.mockito.Mockito.mock(SourceRegistryLookup.class)
    );

    @Test
    void coldCacheRecoversAuthenticatedPolicyAndCachesItWithoutRotatingCredentials() {
        var registry = org.mockito.Mockito.mock(
            com.voltcanary.ingestion.source.SourceRegistryLookup.class
        );
        var coldCache = new SourceRegistryCache();
        var recovering = new SourceResolver(coldCache, new SourceTokenValidator(), registry);
        var original = source("valid-test-token", UUID.randomUUID(), "ACTIVE", "REST");
        var mapping = Map.<String, Object>of(
            "telemetryPolicy",
            Map.of("fields", java.util.List.of())
        );
        var registered = new InternalDataSourceResponse(
            original.accountId(),
            original.deviceId(),
            original.dataSourceId(),
            original.externalId(),
            original.sourceType(),
            original.protocol(),
            original.status(),
            original.tokenPrefix(),
            original.tokenHash(),
            mapping,
            10L
        );
        org.mockito.Mockito.when(registry.tokenPrefix(original.tokenPrefix())).thenReturn(
            java.util.Optional.of(registered)
        );
        assertThat(recovering.resolve(message("valid-test-token")).mapping()).isEqualTo(mapping);
        assertThat(recovering.resolve(message("valid-test-token")).deviceId()).isEqualTo(
            original.deviceId()
        );
        org.mockito.Mockito.verify(registry, org.mockito.Mockito.times(1)).tokenPrefix(
            original.tokenPrefix()
        );
        var outage = org.mockito.Mockito.mock(
            com.voltcanary.ingestion.source.SourceRegistryLookup.class
        );
        org.mockito.Mockito.when(
            outage.tokenPrefix(org.mockito.ArgumentMatchers.anyString())
        ).thenThrow(
            new ApplicationFailure(
                IngestionFailure.SOURCE_REGISTRY_UNAVAILABLE,
                "Source registry unavailable"
            )
        );
        assertThatThrownBy(() ->
            new SourceResolver(
                new SourceRegistryCache(),
                new SourceTokenValidator(),
                outage
            ).resolve(message("another-token"))
        ).isInstanceOf(ApplicationFailure.class);
    }

    @Test
    void resolvesValidSourceToken() {
        String token = "vc_src_live_test_token";
        UUID deviceId = UUID.randomUUID();
        cache.put(source(token, deviceId, "ACTIVE", "REST"), 1L);

        assertThat(resolver.resolve(message(token)).deviceId()).isEqualTo(deviceId);
    }

    @Test
    void rejectsInvalidToken() {
        cache.put(source("different-token", UUID.randomUUID(), "ACTIVE", "REST"), 1L);

        assertThatThrownBy(() ->
            resolver.resolve(message("vc_src_live_test_token"))
        ).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
            assertThat(failure.kind()).isEqualTo(FailureKind.UNAUTHENTICATED)
        );
    }

    @Test
    void rejectsUnknownTokenPrefixFromLocalReadModel() {
        assertThatThrownBy(() -> resolver.resolve(message("vc_src_live_test_token")))
            .isInstanceOfSatisfying(ApplicationFailure.class, failure ->
                assertThat(failure.kind()).isEqualTo(FailureKind.UNAUTHENTICATED)
            )
            .hasMessageContaining("Invalid source token");
    }

    @Test
    void rejectsInactiveSource() {
        String token = "vc_src_live_test_token";
        cache.put(source(token, UUID.randomUUID(), "REVOKED", "REST"), 1L);

        assertThatThrownBy(() -> resolver.resolve(message(token))).isInstanceOfSatisfying(
            ApplicationFailure.class,
            failure -> assertThat(failure.kind()).isEqualTo(FailureKind.FORBIDDEN)
        );
    }

    @Test
    void rejectsTokenBoundToDifferentSubmittedDevice() {
        String token = "vc_src_live_test_token";
        UUID registeredDeviceId = UUID.randomUUID();
        cache.put(source(token, registeredDeviceId, "ACTIVE", "REST"), 1L);

        IncomingTelemetryMessage message = new IncomingTelemetryMessage(
            "sim-fridge-001",
            UUID.randomUUID(),
            null,
            Instant.now(),
            Instant.now(),
            Map.of("activePowerW", 120),
            TelemetryOrigin.httpPush(),
            new IngestionContext(null, token, null, Map.of()),
            false
        );

        assertThatThrownBy(() -> resolver.resolve(message)).isInstanceOfSatisfying(
            ApplicationFailure.class,
            failure -> assertThat(failure.kind()).isEqualTo(FailureKind.FORBIDDEN)
        );
    }

    @Test
    void rejectsTokenBoundToDifferentSubmittedSourceId() {
        String token = "vc_src_live_test_token";
        cache.put(source(token, UUID.randomUUID(), "ACTIVE", "REST"), 1L);

        IncomingTelemetryMessage message = new IncomingTelemetryMessage(
            "different-source",
            null,
            null,
            Instant.now(),
            Instant.now(),
            Map.of("activePowerW", 120),
            TelemetryOrigin.httpPush(),
            new IngestionContext(null, token, null, Map.of()),
            false
        );

        assertThatThrownBy(() -> resolver.resolve(message)).isInstanceOfSatisfying(
            ApplicationFailure.class,
            failure -> assertThat(failure.kind()).isEqualTo(FailureKind.FORBIDDEN)
        );
    }

    @Test
    void rejectsARegisteredMqttSourceWhenTheBrokerBelongsToAnotherAccount() {
        var registered = source(null, UUID.randomUUID(), "ACTIVE", "MQTT");
        cache.put(registered, 1L);
        var message = new IncomingTelemetryMessage(
            registered.externalId(),
            null,
            UUID.randomUUID(),
            Instant.now(),
            Instant.now(),
            Map.of("activePowerW", 120),
            TelemetryOrigin.mqtt("voltcanary/sources/sim-fridge-001/telemetry"),
            IngestionContext.empty(),
            false
        );
        assertThatThrownBy(() -> resolver.resolve(message)).isInstanceOfSatisfying(
            ApplicationFailure.class,
            failure -> assertThat(failure.kind()).isEqualTo(FailureKind.FORBIDDEN)
        );
    }

    @Test
    void resolvesMqttFromLocalReadModel() {
        UUID deviceId = UUID.randomUUID();
        cache.put(source(null, deviceId, "ACTIVE", "MQTT"), 1L);

        IncomingTelemetryMessage message = new IncomingTelemetryMessage(
            "sim-fridge-001",
            null,
            null,
            Instant.now(),
            Instant.now(),
            Map.of("activePowerW", 120),
            TelemetryOrigin.mqtt("voltcanary/sources/sim-fridge-001/telemetry"),
            new IngestionContext(null, null, null, Map.of()),
            false
        );

        assertThat(resolver.resolve(message).deviceId()).isEqualTo(deviceId);
    }

    private IncomingTelemetryMessage message(String token) {
        return new IncomingTelemetryMessage(
            "sim-fridge-001",
            null,
            null,
            Instant.now(),
            Instant.now(),
            Map.of("activePowerW", 120),
            TelemetryOrigin.httpPush(),
            new IngestionContext(null, token, null, Map.of()),
            false
        );
    }

    private InternalDataSourceResponse source(
        String token,
        UUID deviceId,
        String status,
        String protocol
    ) {
        return new InternalDataSourceResponse(
            UUID.randomUUID(),
            deviceId,
            UUID.randomUUID(),
            "sim-fridge-001",
            "SIMULATOR",
            protocol,
            SourceStatus.parse(status),
            token == null ? null : token.substring(0, Math.min(16, token.length())),
            token == null ? null : sha256Hex(token)
        );
    }

    private String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                value.getBytes(StandardCharsets.UTF_8)
            );
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}

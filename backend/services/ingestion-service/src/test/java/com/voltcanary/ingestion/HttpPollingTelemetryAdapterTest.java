package com.voltcanary.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.telemetry.ObservationClock;
import com.voltcanary.ingestion.adapter.api.AdapterFailure;
import com.voltcanary.ingestion.adapter.api.SourceRuntimeConfig;
import com.voltcanary.ingestion.adapter.http.CredentialProvider;
import com.voltcanary.ingestion.adapter.http.HttpPollingResponseMapper;
import com.voltcanary.ingestion.adapter.http.HttpPollingTelemetryAdapter;
import com.voltcanary.ingestion.canonical.AdapterType;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.canonical.ProtocolType;
import com.voltcanary.ingestion.canonical.TransportType;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class HttpPollingTelemetryAdapterTest {

    private static final int RESPONSE_LIMIT_BYTES = 1024 * 1024;
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void rejectsChunkedResponseBeyondBudgetBeforeMapping() throws IOException {
        server = server(exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (var out = exchange.getResponseBody()) {
                out.write(" ".repeat(RESPONSE_LIMIT_BYTES).getBytes(StandardCharsets.UTF_8));
                out.write("{}".getBytes(StandardCharsets.UTF_8));
            }
        });
        var source = config(
            Map.of("url", endpoint("/large"), "pollingInterval", "1s"),
            Map.of(),
            Map.of()
        );
        assertThatThrownBy(() -> adapter(Map.of()).poll(source)).isInstanceOfSatisfying(
            AdapterFailure.class,
            failure ->
                assertThat(AdapterFailure.classify(failure)).isEqualTo(
                    AdapterFailure.Code.RESPONSE_TOO_LARGE
                )
        );
    }

    @Test
    void frozenResponsePreservesTheActualClockAcrossPolls() throws IOException {
        server = server(exchange ->
            respond(
                exchange,
                200,
                exchange.getRequestURI().getPath().equals("/timed")
                    ? "{\"timestamp\":\"2026-01-01T00:00:00Z\",\"metrics\":{\"activePowerW\":301}}"
                    : "{\"metrics\":{\"activePowerW\":301}}"
            )
        );
        var client = adapter(Map.of());
        var timed = config(
            Map.of("url", endpoint("/timed"), "pollingInterval", "1s"),
            Map.of(),
            Map.of()
        );
        var untimed = config(
            Map.of("url", endpoint("/untimed"), "pollingInterval", "1s"),
            Map.of(),
            Map.of()
        );
        var first = client.poll(timed).getFirst();
        var replay = client.poll(timed).getFirst();
        assertThat(first.origin().clock()).isEqualTo(ObservationClock.SOURCE);
        assertThat(replay.occurredAt()).isEqualTo(first.occurredAt());
        for (var sample : List.of(
            client.poll(untimed).getFirst(),
            client.poll(untimed).getFirst()
        )) {
            assertThat(sample.origin().clock()).isEqualTo(ObservationClock.RECEIPT);
            assertThat(sample.occurredAt()).isEqualTo(sample.receivedAt());
            assertThat(sample.origin().adapterVersion()).isEqualTo(untimed.version());
        }
    }

    @Test
    void postRequiresBothCredentialAndExactBody() throws IOException {
        String body = "{\"meter\":\"main\"}";
        server = server(exchange -> {
            if (!"Bearer granted".equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                respond(exchange, 403, "{}");
                return;
            }
            if (
                !"POST".equals(exchange.getRequestMethod()) ||
                !body.equals(
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)
                )
            ) {
                respond(exchange, 400, "{}");
                return;
            }
            respond(
                exchange,
                200,
                """
                {"timestamp":"2026-01-01T00:00:00Z","metrics":{"activePowerW":301}}
                """
            );
        });
        var source = config(
            Map.of(
                "url",
                endpoint("/meter"),
                "pollingInterval",
                "1s",
                "method",
                "POST",
                "requestBody",
                body,
                "credentialHeaders",
                Map.of("Authorization", "token")
            ),
            Map.of(),
            Map.of("token", "credential:meter")
        );
        assertThatThrownBy(() ->
            adapter(Map.of("credential:meter", "Bearer denied")).poll(source)
        ).isInstanceOfSatisfying(AdapterFailure.class, failure ->
            assertThat(AdapterFailure.classify(failure)).isEqualTo(
                AdapterFailure.Code.ACCESS_DENIED
            )
        );
        assertThat(adapter(Map.of("credential:meter", "Bearer granted")).poll(source)).hasSize(1);
    }

    @Test
    void manifestRegistersGenericHttpPollingCapability() {
        HttpPollingTelemetryAdapter adapter = adapter(Map.of());

        assertThat(adapter.adapterId()).isEqualTo("generic-http-polling");
        assertThat(adapter.adapterType()).isEqualTo(AdapterType.GENERIC_HTTP_POLLING);
        assertThat(adapter.manifest().protocol()).isEqualTo(ProtocolType.HTTP);
        assertThat(adapter.manifest().transport()).isEqualTo(TransportType.HTTP);
        assertThat(adapter.manifest().capabilities().polling()).isTrue();
    }

    @Test
    void pollsEndpointAndMapsResponseIntoCanonicalTelemetry() throws IOException {
        server = server(exchange ->
            respond(
                exchange,
                200,
                """
                {
                  "sampledAt": "2026-01-01T00:00:00Z",
                  "payload": {
                    "power": 840.2,
                    "voltage": 230.1
                  }
                }
                """
            )
        );
        SourceRuntimeConfig config = config(
            Map.of("url", endpoint("/reading"), "pollingInterval", "1s", "timeout", "2s"),
            Map.of(
                "timestampPath",
                "sampledAt",
                "metrics",
                Map.of("activePowerW", "payload.power", "voltageV", "payload.voltage")
            ),
            Map.of()
        );

        List<IncomingTelemetryMessage> messages = adapter(Map.of()).poll(config);

        assertThat(messages).hasSize(1);
        IncomingTelemetryMessage message = messages.get(0);
        assertThat(message.sourceId()).isEqualTo(config.sourceId());
        assertThat(message.deviceId()).isEqualTo(config.deviceId());
        assertThat(message.accountId()).isEqualTo(config.accountId());
        assertThat(message.occurredAt()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
        assertThat(message.metrics()).containsEntry("activePowerW", 840.2);
        assertThat(message.metrics()).containsEntry("voltageV", 230.1);
        assertThat(message.origin().adapterType()).isEqualTo(AdapterType.GENERIC_HTTP_POLLING);
        assertThat(message.origin().metadata()).containsEntry("endpointHost", "localhost");
        assertThat(message.context().metadata()).containsEntry("httpStatus", "200");
    }

    @Test
    void resolvesHeadersThroughCredentialReferences() throws IOException {
        server = server(exchange -> {
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            if (!"Bearer resolved-token".equals(authorization)) {
                respond(exchange, 401, "{}");
                return;
            }
            respond(
                exchange,
                200,
                """
                {
                  "timestamp": "2026-01-01T00:00:00Z",
                  "metrics": { "activePowerW": 42.0 }
                }
                """
            );
        });
        SourceRuntimeConfig config = config(
            Map.of(
                "url",
                endpoint("/secure"),
                "pollingInterval",
                "1s",
                "credentialHeaders",
                Map.of("Authorization", "apiToken")
            ),
            Map.of(),
            Map.of("apiToken", "vault://sources/source-1/api-token")
        );

        List<IncomingTelemetryMessage> messages = adapter(
            Map.of("vault://sources/source-1/api-token", "Bearer resolved-token")
        ).poll(config);

        assertThat(messages).hasSize(1);
        assertThat(messages.get(0).metrics()).containsEntry("activePowerW", 42.0);
    }

    @Test
    void refusesUngrantedCredentialBeforeSendingTheRequest() throws IOException {
        var called = new AtomicBoolean();
        server = server(exchange -> {
            called.set(true);
            respond(exchange, 200, "{}");
        });
        var source = config(
            Map.of(
                "url",
                endpoint("/meter"),
                "pollingInterval",
                "1s",
                "credentialHeaders",
                Map.of("Authorization", "token")
            ),
            Map.of(),
            Map.of("token", "credential:meter")
        );
        assertThatThrownBy(() -> adapter(Map.of()).poll(source)).isInstanceOf(
            SecurityException.class
        );
        assertThat(called).isFalse();
    }

    @Test
    void rejectsInvalidConfigBeforePolling() {
        SourceRuntimeConfig config = config(
            Map.of("url", "ftp://example.invalid/reading", "pollingInterval", "1s"),
            Map.of(),
            Map.of()
        );

        assertThatThrownBy(() -> adapter(Map.of()).poll(config))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("http or https");
    }

    private HttpPollingTelemetryAdapter adapter(Map<String, String> credentials) {
        CredentialProvider credentialProvider = (reference, access) ->
            Optional.ofNullable(credentials.get(reference));
        return new HttpPollingTelemetryAdapter(
            HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build(),
            credentialProvider,
            new HttpPollingResponseMapper(new ObjectMapper(), Clock.systemUTC()),
            host -> {}
        );
    }

    private SourceRuntimeConfig config(
        Map<String, Object> adapterConfig,
        Map<String, Object> mapping,
        Map<String, String> credentialReferences
    ) {
        return new SourceRuntimeConfig(
            "source-1",
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            AdapterType.GENERIC_HTTP_POLLING,
            ProtocolType.HTTP,
            TransportType.HTTP,
            SourceStatus.ACTIVE,
            "v1",
            "v1",
            mapping,
            adapterConfig,
            credentialReferences,
            "default",
            1L
        );
    }

    private HttpServer server(ExchangeHandler handler) throws IOException {
        HttpServer httpServer = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        httpServer.createContext("/", handler::handle);
        httpServer.start();
        return httpServer;
    }

    private String endpoint(String path) {
        return "http://localhost:" + server.getAddress().getPort() + path;
    }

    private void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    @FunctionalInterface
    private interface ExchangeHandler {
        void handle(HttpExchange exchange) throws IOException;
    }
}

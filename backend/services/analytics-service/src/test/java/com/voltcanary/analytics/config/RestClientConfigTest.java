package com.voltcanary.analytics.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;

class RestClientConfigTest {

    @Test
    void mlInferenceAndTrainingNeverSendCleartextHttp2Upgrade() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var upgrade = new AtomicReference<String>();
        server.createContext("/ml", exchange -> {
            upgrade.set(exchange.getRequestHeaders().getFirst("Upgrade"));
            exchange.getRequestBody().readAllBytes();
            byte[] response = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            var properties = new AnalyticsDownstreamProperties();
            var config = new RestClientConfig();
            for (var builder : List.of(
                config.mlRestClientBuilder(properties),
                config.mlTrainingRestClientBuilder(properties)
            )) {
                builder
                    .build()
                    .post()
                    .uri("http://127.0.0.1:" + server.getAddress().getPort() + "/ml")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body("{}")
                    .retrieve()
                    .toBodilessEntity();
                assertThat(upgrade.get()).isNull();
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    @Timeout(5)
    void configuredTimeoutBoundsAConnectedButSilentDownstream() throws Exception {
        var release = new CountDownLatch(1);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var executor = Executors.newSingleThreadExecutor();
        server.setExecutor(executor);
        server.createContext("/silent", exchange -> {
            try {
                release.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        server.start();
        try {
            var properties = new AnalyticsDownstreamProperties();
            properties.getTelemetryService().setTimeout(Duration.ofMillis(100));
            var client = new RestClientConfig().telemetryRestClientBuilder(properties).build();
            assertThatThrownBy(() ->
                client
                    .get()
                    .uri("http://127.0.0.1:" + server.getAddress().getPort() + "/silent")
                    .retrieve()
                    .body(String.class)
            )
                .isInstanceOf(ResourceAccessException.class)
                .hasRootCauseInstanceOf(HttpTimeoutException.class);
        } finally {
            release.countDown();
            server.stop(0);
            executor.shutdownNow();
        }
    }

    @Test
    void infiniteDownstreamTimeoutIsRejected() {
        var properties = new AnalyticsDownstreamProperties();
        properties.getMlService().setTimeout(Duration.ZERO);
        assertThatThrownBy(() ->
            new RestClientConfig().mlRestClientBuilder(properties)
        ).isInstanceOf(IllegalArgumentException.class);
    }
}
